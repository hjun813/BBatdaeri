package com.bbatdaeri.backend.tour;

import com.bbatdaeri.backend.BbatdaeriApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "BBATDAERI_MYSQL_TEST", matches = "true")
class TourImportMySqlIntegrationTest {
    // Publicly listed restaurant name and location; numeric content IDs are synthetic test values.
    private static final String FOOD_ID = "990009900001";
    private static final String OTHER_ID = "990009900002";
    private static final String OUT_OF_AREA_ID = "990009900003";
    private static final String KEY = "mock+/=";
    private static final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private static HttpServer upstream;
    private static final List<JsonNode> walkingRequests = new CopyOnWriteArrayList<>();

    @Autowired JdbcTemplate db;
    @Autowired TestRestTemplate http;

    @Test
    void twoCommandRunsDeduplicateAndSwaggerCanRecommendOneRealRestaurant() {
        runImport();
        assertEquals(2, importedCount());
        runImport();
        assertEquals(2, importedCount());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM places WHERE external_id = ?", Integer.class, OUT_OF_AREA_ID));
        assertEquals(List.of("1", "2", "1", "2"), requests.stream().map(request -> request.get("pageNo")).toList());
        for (var request : requests) {
            assertEquals(KEY, request.get("serviceKey"));
            assertEquals("11", request.get("lDongRegnCd"));
            assertEquals("200", request.get("lDongSignguCd"));
            assertEquals("39", request.get("contentTypeId"));
        }

        assertEquals(HttpStatus.OK, http.getForEntity("/swagger-ui/index.html", String.class).getStatusCode());
        var spec = http.getForObject("/v3/api-docs", JsonNode.class);
        assertTrue(spec.path("paths").path("/api/v1/plan-requests").path("post")
                .path("requestBody").path("content").path("application/json").path("examples")
                .has("성동구 식사 한 곳"));

        String email = "tour-" + UUID.randomUUID() + "@example.com";
        String password = "IntegrationTest123!";
        assertEquals(HttpStatus.CREATED, http.postForEntity("/api/v1/auth/signup",
                Map.of("email", email, "password", password, "nickname", "투어검증"), JsonNode.class).getStatusCode());
        var login = http.postForObject("/api/v1/auth/login", Map.of("email", email, "password", password), JsonNode.class);
        var headers = new HttpHeaders();
        headers.setBearerAuth(login.path("accessToken").asText());
        headers.set("Idempotency-Key", "tour-restaurant");
        headers.setContentType(MediaType.APPLICATION_JSON);
        var payload = """
                {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","preferredCategories":["FOOD"],"maxStops":1,
                 "origin":{"latitude":37.543228,"longitude":127.057642},
                 "visitAt":"2027-01-08T18:00:00+09:00","availableMinutes":90}
                """;
        var recommendation = http.exchange("/api/v1/plan-requests", HttpMethod.POST,
                new HttpEntity<>(payload, headers), JsonNode.class);
        assertEquals(HttpStatus.CREATED, recommendation.getStatusCode());
        JsonNode result = recommendation.getBody();
        assertEquals("PLAN_READY", result.path("outcome").asText());
        assertEquals(1, result.at("/plan/steps").size());
        assertEquals("tourapi-" + FOOD_ID, result.at("/plan/steps/0/placeId").asText());
        assertEquals("꿉당 성수점", result.at("/plan/steps/0/name").asText());
        assertTrue(result.at("/plan/steps/0/recommendationReason").asText().contains("운영시간 확인"));
        verifyWalkingPreview(headers);
        verifySavedCommute(headers);

    }

    private void verifyWalkingPreview(HttpHeaders headers) {
        Integer requestCount = db.queryForObject("SELECT COUNT(*) FROM plan_requests", Integer.class);
        var preview = http.exchange("/api/v1/plan-requests/walking-preview", HttpMethod.POST, new HttpEntity<>("""
                {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","transport":"WALK",
                 "visitAt":"2027-01-08T18:00:00+09:00","availableMinutes":120,"preferredCategories":["FOOD"],"maxStops":1,
                 "origin":{"latitude":37.5432,"longitude":127.0576},
                 "returnTo":{"latitude":37.549,"longitude":127.055}}
                """, headers), JsonNode.class);
        assertEquals(HttpStatus.OK, preview.getStatusCode());
        assertEquals("no-store", preview.getHeaders().getCacheControl());
        var body = preview.getBody();
        assertEquals("TMAP", body.path("provider").asText());
        assertEquals("PLAN_READY", body.path("outcome").asText());
        assertEquals("tourapi-" + FOOD_ID, body.at("/steps/0/placeId").asText());
        assertEquals(120, body.at("/legs/0/walkSeconds").asInt());
        assertEquals(240, body.at("/legs/1/walkSeconds").asInt());
        assertEquals(360, body.path("totalWalkingSeconds").asInt());
        assertEquals(300, body.path("directWalkingSeconds").asInt());
        assertEquals(60, body.path("extraWalkingSeconds").asInt());
        assertEquals(51, body.path("totalMinutes").asInt());
        assertEquals("2027-01-08T18:51:00+09:00", body.path("estimatedHomeAt").asText());
        assertEquals(requestCount, db.queryForObject("SELECT COUNT(*) FROM plan_requests", Integer.class));
        assertEquals(3, walkingRequests.size());
        assertEquals(127.0576, walkingRequests.getFirst().path("startX").asDouble());
        assertEquals(37.5432, walkingRequests.getFirst().path("startY").asDouble());
        assertEquals(127.055, walkingRequests.get(1).path("endX").asDouble());
        assertEquals(37.549, walkingRequests.get(1).path("endY").asDouble());
    }

    private void verifySavedCommute(HttpHeaders headers) {
        var stationSearch = http.exchange("/api/v1/stops?query=성수역", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertEquals("S1102-0211", stationSearch.getBody().at("/0/stationId").asText());

        String endpoint = "/api/v1/users/me/commute";
        assertEquals(HttpStatus.NOT_FOUND, http.exchange(endpoint, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getStatusCode());
        var saved = http.exchange(endpoint, HttpMethod.PUT, new HttpEntity<>("""
                {"workStationId":"S1102-0211","homeStationId":"S1102-0210","transport":"WALK","avoidCategory":"CAFE"}
                """, headers), JsonNode.class);
        assertEquals(HttpStatus.OK, saved.getStatusCode());
        assertEquals("S1102-0211", saved.getBody().at("/workStation/stationId").asText());
        assertEquals("S1102-0210", saved.getBody().at("/homeStation/stationId").asText());
        assertEquals(saved.getBody(), http.exchange(endpoint, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getBody());

        String noCoordinates = """
                {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","preferredCategories":["RESTAURANT"],
                 "visitAt":"2027-01-08T18:00:00+09:00","maxStops":1,"availableMinutes":120}
                """;
        headers.set("Idempotency-Key", "saved-commute");
        var recommendation = http.exchange("/api/v1/plan-requests", HttpMethod.POST,
                new HttpEntity<>(noCoordinates, headers), JsonNode.class);
        assertEquals(HttpStatus.CREATED, recommendation.getStatusCode());
        assertEquals("PLAN_READY", recommendation.getBody().path("outcome").asText());
        assertEquals("CAFE", recommendation.getBody().at("/conditions/avoidCategory").asText());
        assertEquals("tourapi-" + FOOD_ID, recommendation.getBody().at("/plan/steps/0/placeId").asText());
        var preview = http.exchange("/api/v1/plan-requests/walking-preview", HttpMethod.POST,
                new HttpEntity<>(noCoordinates, headers), JsonNode.class);
        assertEquals(HttpStatus.OK, preview.getStatusCode());
        assertEquals("PLAN_READY", preview.getBody().path("outcome").asText());
        assertEquals("tourapi-" + FOOD_ID, preview.getBody().at("/steps/0/placeId").asText());
        assertEquals(6, walkingRequests.size());
        assertEquals(saved.getBody().at("/workStation/longitude").asDouble(), walkingRequests.get(3).path("startX").asDouble());
        assertEquals(saved.getBody().at("/homeStation/latitude").asDouble(), walkingRequests.get(4).path("endY").asDouble());
    }

    private int importedCount() {
        return db.queryForObject("""
                SELECT COUNT(*) FROM places WHERE source_type = 'TOUR_API' AND area_code = 'SEOUL_SEONGDONG'
                    AND external_id IN (?, ?)
                """, Integer.class, FOOD_ID, OTHER_ID);
    }

    private void runImport() {
        try (var job = new SpringApplicationBuilder(BbatdaeriApplication.class)
                .web(WebApplicationType.NONE).profiles("local", "tour-import")
                .run("--bbatdaeri.tour-import.base-url=http://127.0.0.1:" + upstream.getAddress().getPort(),
                        "--bbatdaeri.tour-import.service-key=" + KEY, "--bbatdaeri.tour-import.content-types=39",
                        "--bbatdaeri.tour-import.region=11200")) {
            assertTrue(job.isActive());
        }
    }

    @DynamicPropertySource
    static void mockTourUpstream(DynamicPropertyRegistry properties) throws IOException {
        upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/areaBasedList2", exchange -> {
            Map<String, String> query = Arrays.stream(exchange.getRequestURI().getRawQuery().split("&"))
                    .map(part -> part.split("=", 2))
                    .collect(Collectors.toMap(pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
            requests.add(query);
            String valid = """
                    {"contentid":"%s","contenttypeid":"39","title":"꿉당 성수점",
                     "addr1":"서울특별시 성동구 성수이로20길 10","mapx":"127.057642","mapy":"37.543228",
                     "lDongRegnCd":"11","lDongSignguCd":"200","lclsSystm3":"FD010100","modifiedtime":"20261130103047"}
                    """.formatted(FOOD_ID);
            String outside = valid.replace(FOOD_ID, OUT_OF_AREA_ID).replace("성동구", "강남구")
                    .replace("\"200\"", "\"680\"");
            boolean first = "1".equals(query.get("pageNo"));
            // The live API reports a smaller numOfRows on its final page.
            String items = first ? "[" + valid + "," + outside + "]"
                    : valid.replace(FOOD_ID, OTHER_ID).replace("꿉당 성수점", "테스트 음식점").replace("127.057642", "127.0648").replace("FD010100", "FD050100");
            byte[] body = """
                    {"response":{"header":{"resultCode":"0000"},
                     "body":{"items":{"item":%s},"numOfRows":%d,"pageNo":%d,"totalCount":3}}}
                    """.formatted(items, first ? 2 : 1, first ? 1 : 2).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        upstream.createContext("/walking", exchange -> {
            JsonNode request = new ObjectMapper().readTree(exchange.getRequestBody());
            if (!"POST".equals(exchange.getRequestMethod()) || !"version=1".equals(exchange.getRequestURI().getQuery())
                    || !"tmap-test-key".equals(exchange.getRequestHeaders().getFirst("appKey"))
                    || !"WGS84GEO".equals(request.path("reqCoordType").asText())) {
                exchange.sendResponseHeaders(400, -1);
                exchange.close();
                return;
            }
            walkingRequests.add(request);
            int seconds = request.path("endY").asDouble() == 37.543228 ? 120
                    : request.path("startY").asDouble() == 37.543228 ? 240 : 300;
            byte[] response = ("""
                    {"features":[{"properties":{"totalTime":%s,"totalDistance":150}}]}
                    """).formatted(seconds).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        upstream.start();
        properties.add("bbatdaeri.tour-import.base-url", () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
        properties.add("bbatdaeri.tmap.walking-url", () -> "http://127.0.0.1:" + upstream.getAddress().getPort() + "/walking");
        properties.add("bbatdaeri.tmap.app-key", () -> "tmap-test-key");
    }

    @AfterAll
    static void stopUpstream() {
        if (upstream != null) {
            upstream.stop(0);
        }
    }
}
