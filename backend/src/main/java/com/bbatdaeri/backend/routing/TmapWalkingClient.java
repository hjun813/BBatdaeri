package com.bbatdaeri.backend.routing;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Coordinate;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TmapWalkingClient {
    private static final URI CAR_ENDPOINT = URI.create("https://apis.openapi.sk.com/tmap/routes?version=1");
    private static final URI TRANSIT_ENDPOINT = URI.create("https://apis.openapi.sk.com/transit/routes");
    private static final long CACHE_TTL_MS = Duration.ofHours(24).toMillis();
    private static final int MAX_CACHE_SIZE = 500;

    private final String appKey;
    private final URI endpoint;
    private final RestClient http;
    private final OdsayTransitClient odsay;
    private final ConcurrentHashMap<String, CachedRoute> routeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<WalkingLegKey, CachedLeg> legCache = new ConcurrentHashMap<>();

    public TmapWalkingClient(String walkingUrl, String appKey) {
        this(walkingUrl, appKey, new OdsayTransitClient(""));
    }

    @Autowired
    public TmapWalkingClient(@Value("${bbatdaeri.tmap.walking-url}") String walkingUrl,
                             @Value("${bbatdaeri.tmap.app-key}") String appKey,
                             OdsayTransitClient odsay) {
        this.appKey = appKey.strip();
        this.odsay = odsay;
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
        var cacheKey = new WalkingLegKey(from, to);
        CachedLeg cached = legCache.get(cacheKey);
        long now = System.currentTimeMillis();
        if (cached != null && now < cached.expiresAtMs()) {
            return cached.value();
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
                    Leg result = new Leg(seconds, meters);
                    if (legCache.size() >= MAX_CACHE_SIZE) legCache.clear();
                    legCache.put(cacheKey, new CachedLeg(result, now + CACHE_TTL_MS));
                    return result;
                }
            }
        }
        throw ApiException.unavailable("TMAP 응답에 유효한 도보 시간 및 거리가 없습니다.");
    }

    public RoutePath routePath(String transport, List<Coordinate> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            return new RoutePath("TMAP", 0, 0, List.of());
        }
        String mode = transport == null ? "TRANSIT" : transport.toUpperCase(Locale.ROOT);
        String cacheKey = coordKey(mode, waypoints);
        long now = System.currentTimeMillis();
        CachedRoute cached = routeCache.get(cacheKey);
        if (cached != null && now < cached.expiresAtMs()) {
            return cached.value();
        }

        if (!"TRANSIT".equals(mode) || !odsay.isConfigured()) {
            requireKey();
        }

        int totalSeconds = 0;
        int totalMeters = 0;
        String provider = "TMAP";
        List<PathSegment> segments = new ArrayList<>();
        for (int i = 0; i < waypoints.size() - 1; i++) {
            Coordinate from = waypoints.get(i);
            Coordinate to = waypoints.get(i + 1);
            if (from == null || to == null || from.equals(to)) continue;
            RoutePath legPath = switch (mode) {
                case "WALK" -> geoJsonPath(endpoint, from, to, "WALK", "도보", "#10B981");
                case "CAR" -> geoJsonPath(CAR_ENDPOINT, from, to, "CAR", "자차", "#0F6B46");
                default -> resolveTransitLeg(from, to);
            };
            provider = legPath.provider();
            totalSeconds += legPath.totalSeconds();
            totalMeters += legPath.totalMeters();
            segments.addAll(legPath.segments());
        }
        RoutePath result = new RoutePath(provider, totalSeconds, totalMeters, segments);
        if (!segments.isEmpty()) {
            if (routeCache.size() >= MAX_CACHE_SIZE) routeCache.clear();
            routeCache.put(cacheKey, new CachedRoute(result, now + CACHE_TTL_MS));
        }
        return result;
    }

    private RoutePath resolveTransitLeg(Coordinate from, Coordinate to) {
        if (odsay.isConfigured()) {
            try {
                return odsay.transitPath(from, to);
            } catch (ApiException odsayError) {
                if (!appKey.isEmpty()) {
                    return transitPath(from, to);
                }
                throw odsayError;
            }
        }
        return transitPath(from, to);
    }

    private static String coordKey(String prefix, List<Coordinate> waypoints) {
        StringBuilder sb = new StringBuilder(prefix);
        for (Coordinate c : waypoints) {
            if (c == null) continue;
            sb.append('|')
                    .append(String.format(Locale.ROOT, "%.4f,%.4f", c.latitude(), c.longitude()));
        }
        return sb.toString();
    }

    private RoutePath geoJsonPath(URI uri, Coordinate from, Coordinate to, String mode, String label, String color) {
        JsonNode response;
        try {
            response = http.post().uri(uri).header("appKey", appKey)
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("startX", from.longitude(), "startY", from.latitude(),
                            "endX", to.longitude(), "endY", to.latitude(),
                            "reqCoordType", "WGS84GEO", "resCoordType", "WGS84GEO",
                            "startName", "Start", "endName", "End", "searchOption", "0"))
                    .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException error) {
            throw ApiException.unavailable("TMAP 경로를 불러오지 못했습니다. HTTP " + error.getStatusCode().value());
        } catch (RestClientException error) {
            throw ApiException.unavailable("TMAP 경로 서비스에 연결할 수 없습니다.");
        }
        int totalSeconds = 0;
        int totalMeters = 0;
        List<List<Double>> coords = new ArrayList<>();
        if (response != null) {
            for (JsonNode feature : response.path("features")) {
                JsonNode props = feature.path("properties");
                if (totalSeconds == 0 && props.path("totalTime").isNumber()) {
                    totalSeconds = props.path("totalTime").asInt(0);
                }
                if (totalMeters == 0 && props.path("totalDistance").isNumber()) {
                    totalMeters = props.path("totalDistance").asInt(0);
                }
                JsonNode geom = feature.path("geometry");
                if ("LineString".equals(geom.path("type").asText())) {
                    for (JsonNode pt : geom.path("coordinates")) {
                        if (pt.isArray() && pt.size() >= 2) {
                            coords.add(List.of(pt.get(1).asDouble(), pt.get(0).asDouble()));
                        }
                    }
                }
            }
        }
        if (coords.size() < 2) {
            coords = List.of(List.of(from.latitude(), from.longitude()), List.of(to.latitude(), to.longitude()));
        }
        return new RoutePath("TMAP", totalSeconds, totalMeters, List.of(new PathSegment(mode, label, color, coords)));
    }

    private RoutePath transitPath(Coordinate from, Coordinate to) {
        JsonNode response;
        try {
            response = http.post().uri(TRANSIT_ENDPOINT).header("appKey", appKey)
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("startX", String.valueOf(from.longitude()), "startY", String.valueOf(from.latitude()),
                            "endX", String.valueOf(to.longitude()), "endY", String.valueOf(to.latitude()),
                            "count", 1, "lang", 0, "format", "json"))
                    .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException error) {
            throw ApiException.unavailable("TMAP 대중교통 경로를 불러오지 못했습니다. HTTP " + error.getStatusCode().value());
        } catch (RestClientException error) {
            throw ApiException.unavailable("TMAP 대중교통 서비스에 연결할 수 없습니다.");
        }
        JsonNode itinerary = response == null ? null : response.path("metaData").path("plan").path("itineraries").path(0);
        if (itinerary == null || itinerary.isMissingNode()) {
            throw ApiException.unavailable("대중교통 경로를 찾지 못했습니다.");
        }
        int totalSeconds = itinerary.path("totalTime").asInt(0);
        int totalMeters = itinerary.path("totalDistance").asInt(0);
        List<PathSegment> segments = new ArrayList<>();
        for (JsonNode leg : itinerary.path("legs")) {
            String mode = leg.path("mode").asText("WALK");
            String route = leg.path("route").asText("").strip();
            String rawColor = leg.path("routeColor").asText("").strip();
            String color = rawColor.matches("[0-9A-Fa-f]{6}") ? "#" + rawColor
                    : "WALK".equals(mode) ? "#10B981" : "BUS".equals(mode) ? "#2563EB" : "#0F6B46";
            String label = route.isEmpty() ? ("WALK".equals(mode) ? "도보" : mode) : route;
            List<List<Double>> coords = new ArrayList<>();
            parseLinestring(leg.path("passShape").path("linestring").asText(""), coords);
            if (coords.isEmpty()) {
                for (JsonNode step : leg.path("steps")) {
                    parseLinestring(step.path("linestring").asText(""), coords);
                }
            }
            if (coords.isEmpty()) {
                JsonNode s = leg.path("start");
                JsonNode e = leg.path("end");
                if (s.path("lat").isNumber() && e.path("lat").isNumber()) {
                    coords.add(List.of(s.path("lat").asDouble(), s.path("lon").asDouble()));
                    coords.add(List.of(e.path("lat").asDouble(), e.path("lon").asDouble()));
                }
            }
            if (coords.size() >= 2) {
                segments.add(new PathSegment(mode, label, color, coords));
            }
        }
        return new RoutePath("TMAP", totalSeconds, totalMeters, segments);
    }

    private static void parseLinestring(String raw, List<List<Double>> out) {
        if (raw == null || raw.isBlank()) return;
        for (String pair : raw.strip().split("\\s+")) {
            String[] xy = pair.split(",");
            if (xy.length >= 2) {
                try {
                    double lng = Double.parseDouble(xy[0]);
                    double lat = Double.parseDouble(xy[1]);
                    out.add(List.of(lat, lng));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    private record CachedRoute(RoutePath value, long expiresAtMs) {}
    private record WalkingLegKey(Coordinate from, Coordinate to) {}
    private record CachedLeg(Leg value, long expiresAtMs) {}

    public record Leg(int seconds, int meters) {}
    public record PathSegment(String mode, String label, String color, List<List<Double>> coords) {}
    public record RoutePath(String provider, int totalSeconds, int totalMeters, List<PathSegment> segments) {}
}
