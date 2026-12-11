package com.bbatdaeri.backend.tour;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
class TourApiClient {
    private final String baseUrl;
    private final String serviceKey;
    private final RestClient http;

    TourApiClient(@Value("${bbatdaeri.tour-import.base-url}") String baseUrl,
                  @Value("${bbatdaeri.tour-import.service-key}") String serviceKey) {
        this.baseUrl = baseUrl;
        this.serviceKey = serviceKey.strip();
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4)).build());
        requests.setReadTimeout(Duration.ofSeconds(20));
        http = RestClient.builder().requestFactory(requests).build();
    }

    void requireKey() {
        if (serviceKey.isEmpty()) {
            throw new IllegalStateException("공공데이터포털의 TourAPI 일반 인증키(Decoding)를 BBATDAERI_TOUR_API_KEY에 설정해 주세요.");
        }
    }

    Page places(PlaceType type, TourRegion region, int page, int pageSize) {
        var query = query("areaBasedList2", page, pageSize)
                .queryParam("arrange", "A")
                .queryParam("contentTypeId", type.contentTypeId())
                .queryParamIfPresent("lDongRegnCd", Optional.ofNullable(region.province()))
                .queryParamIfPresent("lDongSignguCd", Optional.ofNullable(region.district()));
        return fetch(query, "contentTypeId=" + type.contentTypeId(), page);
    }

    List<JsonNode> regionCodes(String province) {
        var query = query("ldongCode2", 1, 1000)
                .queryParamIfPresent("lDongRegnCd", Optional.ofNullable(province));
        Page result = fetch(query, "ldongCode2", 1);
        if (result.items().size() < result.totalCount()) {
            throw new IllegalStateException("TourAPI 법정동 코드 목록이 잘렸습니다.");
        }
        return result.items();
    }

    private UriComponentsBuilder query(String path, int page, int pageSize) {
        return UriComponentsBuilder.fromUriString(baseUrl).pathSegment(path)
                .queryParam("serviceKey", "{serviceKey}")
                .queryParam("MobileOS", "ETC")
                .queryParam("MobileApp", "Bbatdaeri")
                .queryParam("_type", "json")
                .queryParam("pageNo", page)
                .queryParam("numOfRows", pageSize);
    }

    private Page fetch(UriComponentsBuilder query, String operation, int page) {
        var uri = query.encode().buildAndExpand(serviceKey).toUri();
        JsonNode result;
        String context = " · " + operation + " · page=" + page;
        try {
            result = http.get().uri(uri).accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException error) {
            throw new IllegalStateException("TourAPI 요청이 실패했습니다. HTTP " + error.getStatusCode().value() + context);
        } catch (RestClientException error) {
            // The upstream URL includes the key, so do not expose the raw exception.
            throw new IllegalStateException("TourAPI 연결 또는 응답 형식을 확인해 주세요." + context);
        }
        if (result == null) {
            throw new IllegalStateException("TourAPI 응답 본문이 비어 있습니다." + context);
        }
        JsonNode response = result.path("response");
        String code = response.path("header").path("resultCode").asText();
        if (!code.equals("0000") && !code.equals("00")) {
            String safeCode = code.matches("[0-9]{1,6}") ? code : "unknown";
            throw new IllegalStateException("TourAPI 결과 오류 " + safeCode
                    + " · 활용 승인과 일반 인증키(Decoding)를 확인해 주세요." + context);
        }
        JsonNode body = response.path("body");
        int total = body.path("totalCount").asInt(-1);
        int returnedPage = body.path("pageNo").asInt(-1);
        if (total < 0 || (total > 0 && returnedPage != page)) {
            throw new IllegalStateException("TourAPI 페이지 정보가 유효하지 않습니다." + context);
        }
        List<JsonNode> items = new ArrayList<>();
        JsonNode value = body.path("items").path("item");
        if (value.isArray()) {
            value.forEach(items::add);
        } else if (value.isObject()) {
            items.add(value);
        }
        return new Page(items, total);
    }

    record Page(List<JsonNode> items, int totalCount) {}
}
