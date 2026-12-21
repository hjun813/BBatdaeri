package com.bbatdaeri.backend.routing;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Coordinate;
import com.bbatdaeri.backend.routing.TmapWalkingClient.PathSegment;
import com.bbatdaeri.backend.routing.TmapWalkingClient.RoutePath;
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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Component
public class OdsayTransitClient {
    private static final String SEARCH_URL = "https://api.odsay.com/v1/api/searchPubTransPathT";
    private final String apiKey;
    private final RestClient http;

    public OdsayTransitClient(@Value("${bbatdaeri.odsay.api-key:}") String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    public RoutePath transitPath(Coordinate from, Coordinate to) {
        if (!isConfigured()) {
            throw ApiException.unavailable("ODsay API 키가 설정되지 않았습니다.");
        }
        String encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        URI uri = UriComponentsBuilder.fromUriString(SEARCH_URL)
                .queryParam("SX", from.longitude())
                .queryParam("SY", from.latitude())
                .queryParam("EX", to.longitude())
                .queryParam("EY", to.latitude())
                .queryParam("apiKey", encodedKey)
                .build(true)
                .toUri();
        JsonNode response;
        try {
            response = http.get().uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException error) {
            throw ApiException.unavailable("ODsay 대중교통 경로를 불러오지 못했습니다. HTTP " + error.getStatusCode().value());
        } catch (RestClientException error) {
            throw ApiException.unavailable("ODsay 대중교통 서비스에 연결할 수 없습니다.");
        }
        if (response == null || response.has("error")) {
            String msg = response == null ? "응답 없음" : response.path("error").path("msg").asText("알 수 없는 오류");
            throw ApiException.unavailable("ODsay 대중교통 오류: " + msg);
        }
        JsonNode path = response.path("result").path("path").path(0);
        if (path.isMissingNode()) {
            throw ApiException.unavailable("ODsay에서 대중교통 경로를 찾지 못했습니다.");
        }
        int totalSeconds = path.path("info").path("totalTime").asInt(0) * 60;
        int totalMeters = (int) Math.round(path.path("info").path("totalDistance").asDouble(0));

        List<PathSegment> segments = new ArrayList<>();
        List<Double> prevPoint = List.of(from.latitude(), from.longitude());
        JsonNode subPaths = path.path("subPath");

        for (int i = 0; i < subPaths.size(); i++) {
            JsonNode sub = subPaths.get(i);
            int trafficType = sub.path("trafficType").asInt(3);

            if (trafficType == 1 || trafficType == 2) {
                String mode = trafficType == 1 ? "SUBWAY" : "BUS";
                JsonNode lane = sub.path("lane").path(0);
                String label = trafficType == 1
                        ? lane.path("name").asText("지하철")
                        : lane.path("busNo").asText("버스") + "번";
                String color = trafficType == 1
                        ? subwayColor(lane.path("subwayCode").asInt(0))
                        : "#2563EB";

                List<List<Double>> coords = new ArrayList<>();
                for (JsonNode st : sub.path("passStopList").path("stations")) {
                    double lat = st.path("y").asDouble(Double.NaN);
                    double lng = st.path("x").asDouble(Double.NaN);
                    if (Double.isFinite(lat) && Double.isFinite(lng)) {
                        coords.add(List.of(lat, lng));
                    }
                }
                if (coords.isEmpty()) {
                    double sy = sub.path("startY").asDouble(Double.NaN);
                    double sx = sub.path("startX").asDouble(Double.NaN);
                    double ey = sub.path("endY").asDouble(Double.NaN);
                    double ex = sub.path("endX").asDouble(Double.NaN);
                    if (Double.isFinite(sy) && Double.isFinite(sx) && Double.isFinite(ey) && Double.isFinite(ex)) {
                        coords.add(List.of(sy, sx));
                        coords.add(List.of(ey, ex));
                    }
                }
                if (coords.size() >= 2) {
                    // Connect previous anchor to transit start with a short walk if needed
                    List<Double> startPt = coords.get(0);
                    if (!prevPoint.equals(startPt) && segments.isEmpty()) {
                        segments.add(new PathSegment("WALK", "도보", "#10B981", List.of(prevPoint, startPt)));
                    }
                    segments.add(new PathSegment(mode, label, color, coords));
                    prevPoint = coords.get(coords.size() - 1);
                }
            } else if (trafficType == 3) {
                // Walk segment connecting previous point to next transit start or final destination
                List<Double> nextPoint = findNextAnchor(subPaths, i + 1, to);
                if (nextPoint != null && !prevPoint.equals(nextPoint)) {
                    segments.add(new PathSegment("WALK", "도보", "#10B981", List.of(prevPoint, nextPoint)));
                    prevPoint = nextPoint;
                }
            }
        }

        List<Double> destPt = List.of(to.latitude(), to.longitude());
        if (!segments.isEmpty() && !prevPoint.equals(destPt)) {
            segments.add(new PathSegment("WALK", "도보", "#10B981", List.of(prevPoint, destPt)));
        }

        return new RoutePath("ODSAY", totalSeconds, totalMeters, segments);
    }

    private static List<Double> findNextAnchor(JsonNode subPaths, int nextIdx, Coordinate destination) {
        for (int j = nextIdx; j < subPaths.size(); j++) {
            JsonNode next = subPaths.get(j);
            JsonNode firstStation = next.path("passStopList").path("stations").path(0);
            if (!firstStation.isMissingNode()) {
                double lat = firstStation.path("y").asDouble(Double.NaN);
                double lng = firstStation.path("x").asDouble(Double.NaN);
                if (Double.isFinite(lat) && Double.isFinite(lng)) {
                    return List.of(lat, lng);
                }
            }
            double sy = next.path("startY").asDouble(Double.NaN);
            double sx = next.path("startX").asDouble(Double.NaN);
            if (Double.isFinite(sy) && Double.isFinite(sx)) {
                return List.of(sy, sx);
            }
        }
        return List.of(destination.latitude(), destination.longitude());
    }

    private static String subwayColor(int code) {
        return switch (code) {
            case 1 -> "#0052A4";
            case 2 -> "#00A84D";
            case 3 -> "#EF7C1C";
            case 4 -> "#00A5DE";
            case 5 -> "#996CAC";
            case 6 -> "#CD7C2F";
            case 7 -> "#747F00";
            case 8 -> "#E6186C";
            case 9 -> "#BDB092";
            case 101 -> "#0090D2"; // 공항철도
            case 104 -> "#77C4A3"; // 경의중앙선
            case 108 -> "#0C8E72"; // 경춘선
            case 109 -> "#D4003B"; // 신분당선
            case 113 -> "#B0CE18"; // 우이신설선
            case 116 -> "#F5A200"; // 수인분당선
            case 117 -> "#6789CA"; // 신림선
            default -> "#0F6B46";
        };
    }
}
