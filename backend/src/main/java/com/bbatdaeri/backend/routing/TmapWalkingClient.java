package com.bbatdaeri.backend.routing;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Coordinate;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

@Component
public class TmapWalkingClient {
    private final String appKey;
    private final URI endpoint;
    private final RestClient http;

    public TmapWalkingClient(@Value("${bbatdaeri.tmap.walking-url}") String walkingUrl,
                             @Value("${bbatdaeri.tmap.app-key}") String appKey) {
        this.appKey = appKey.strip();
        endpoint = UriComponentsBuilder.fromUriString(walkingUrl).queryParam("version", "1").build().toUri();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        http = RestClient.builder().requestFactory(factory).build();
    }

    public void requireKey() {
        if (appKey.isEmpty()) {
            throw ApiException.unavailable("TMAP 보행자 경로안내 앱 키가 필요합니다. BBATDAERI_TMAP_APP_KEY를 설정해 주세요.");
        }
    }

    public Leg walkingLeg(Coordinate from, Coordinate to) {
        if (from.equals(to)) {
            return new Leg(0, 0);
        }
        requireKey();
        JsonNode response;
        try {
            response = http.post().uri(endpoint).header("appKey", appKey)
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("startX", from.longitude(), "startY", from.latitude(),
                            "endX", to.longitude(), "endY", to.latitude(),
                            "reqCoordType", "WGS84GEO", "resCoordType", "WGS84GEO",
                            "startName", "Start", "endName", "End", "searchOption", "0"))
                    .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException error) {
            throw ApiException.unavailable("TMAP이 도보 경로를 반환하지 못했습니다. HTTP "
                    + error.getStatusCode().value());
        } catch (RestClientException error) {
            throw ApiException.unavailable("TMAP 도보 경로 서비스에 연결할 수 없습니다.");
        }
        if (response != null) {
            for (JsonNode feature : response.path("features")) {
                JsonNode properties = feature.path("properties");
                int seconds = properties.path("totalTime").asInt(-1);
                int meters = properties.path("totalDistance").asInt(-1);
                if (seconds >= 0 && seconds <= 86400 && meters >= 0) {
                    return new Leg(seconds, meters);
                }
            }
        }
        throw ApiException.unavailable("TMAP 응답에 유효한 도보 시간 및 거리가 없습니다.");
    }

    public record Leg(int seconds, int meters) {}
}
