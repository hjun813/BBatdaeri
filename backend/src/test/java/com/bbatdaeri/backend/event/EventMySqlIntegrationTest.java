package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.event.EventData.*;
import com.bbatdaeri.backend.tour.TourRegionResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.bbatdaeri.backend.event.EventData.SEOUL;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "BBATDAERI_MYSQL_TEST", matches = "true")
class EventMySqlIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EventImport importer;
    @Autowired JdbcTemplate database;
    @Autowired TourRegionResolver regions;
    @TempDir Path files;

    @Test
    void deduplicatesSessionsPlansMealsAroundShowtimeAndRejectsLateOrCanceledSessions() throws Exception {
        var day = LocalDate.now(SEOUL).plusDays(2);
        var lateShow = at(day, 19, 30);
        var earlyShow = at(day, 18, 5);
        var movieVenue = new Venue("test-movie", "시사회 극장", "TEST_AREA", 35.26000, 129.20620);
        var theater = new Venue("test-show", "시사회 공연장", "TEST_AREA", 35.26000, 129.20000);
        var movie = new Input("test-main", Kind.MOVIE, "시사회 영화", movieVenue, lateShow, lateShow.plusMinutes(60), null, false);
        var canceled = new Input("test-canceled", Kind.MOVIE, "취소된 영화", movieVenue,
                lateShow.plusMinutes(30), lateShow.plusMinutes(90), null, true);
        var performance = new Input("test-show", Kind.PERFORMANCE, "시사회 공연", theater,
                earlyShow, earlyShow.plusMinutes(55), null, false);
        var file = files.resolve("sessions.json");
        json.writeValue(file.toFile(), List.of(movie, canceled, performance));
        assertEquals(3, importer.curated(file));
        assertEquals(3, importer.curated(file));
        assertEquals(3, database.queryForObject("""
                SELECT COUNT(*) FROM event_sessions s JOIN events e ON e.event_id = s.event_id
                WHERE e.source_type = 'CURATED'
                """, Integer.class));
        database.update("""
                INSERT INTO places (place_id, source_type, external_id, name, category, latitude, longitude, expected_stay_min, food_type)
                VALUES ('session-food', 'TEST', 'session-food', '검증 식당', 'FOOD', 35.26000, 129.20100, 35, 'RESTAURANT')
                """);

        String auth = login();
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/event-sessions'].get").exists());
        var listed = json.readTree(mvc.perform(get("/api/v1/event-sessions").header("Authorization", auth).param("date", day.toString())
                        .param("kind", "MOVIE").param("areaCode", "TEST_AREA"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsByteArray());
        assertEquals(lateShow, OffsetDateTime.parse(listed.at("/0/session/startsAt").asText()));

        var before = recommend(auth, at(day, 18, 0), "MOVIE");
        assertEquals("PLAN_READY", before.path("outcome").asText());
        assertEquals("RESTAURANT", before.at("/conditions/categories/0").asText());
        assertEquals("검증 식당", before.at("/plan/steps/0/name").asText());
        assertEquals(lateShow.toInstant(), OffsetDateTime.parse(before.at("/plan/steps/1/arriveAt").asText()).toInstant());

        var after = recommend(auth, at(day, 18, 0), "PERFORMANCE");
        assertEquals("PERFORMANCE", after.at("/plan/steps/0/category").asText());
        assertEquals("검증 식당", after.at("/plan/steps/1/name").asText());
        assertEquals("NO_MATCH", recommend(auth, lateShow.minusMinutes(1), "MOVIE").path("outcome").asText());

        String request = before.path("requestId").asText();
        String plan = before.at("/plan/planId").asText();
        String path = "/api/v1/plan-requests/" + request;
        mvc.perform(put(path + "/confirmation").header("Authorization", auth).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("planId", plan))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CONFIRMED"));

        var canceledMain = new Input(movie.eventId(), movie.kind(), movie.title(), movie.venue(), movie.startsAt(),
                movie.endsAt(), null, true);
        json.writeValue(file.toFile(), List.of(canceledMain, canceled, performance));
        importer.curated(file);
        mvc.perform(get(path + "/versions/" + plan).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.steps[1].eventSession.status").value("CANCELED"));
        mvc.perform(put(path + "/confirmation").header("Authorization", auth).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("planId", plan))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVENT_SESSION_UNAVAILABLE"));
        assertEquals("NO_MATCH", recommend(auth, at(day, 18, 0), "MOVIE").path("outcome").asText());
    }

    @Test
    void refetchesKopisWithoutDuplicatesAndKeepsConfirmedDataWhenTheSupplierFails() throws IOException {
        var day = LocalDate.now(SEOUL).plusDays(1).format(DateTimeFormatter.ofPattern("uuuu.MM.dd"));
        var fail = new AtomicBoolean();
        var transientBadRequest = new AtomicBoolean(true);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pblprfr", request -> {
            assertTrue(URLDecoder.decode(request.getRequestURI().getRawQuery(), UTF_8).contains("service=sample+/="));
            if (request.getRequestURI().getPath().endsWith("/PF2026")) {
                if (transientBadRequest.getAndSet(false)) {
                    respond(request, 400, "");
                    return;
                }
                if (fail.get()) {
                    respond(request, 503, "");
                    return;
                }
                respond(request, 200, """
                        <dbs><db><mt20id>PF2026</mt20id><mt10id>FC2026</mt10id><prfnm>검증 공연</prfnm>
                        <poster>http://example.org/show.jpg</poster>
                        <prfpdfrom>%s</prfpdfrom><prfpdto>%s</prfpdto><prfstate>공연예정</prfstate>
                        <dtguidance>매일(19:00,21:00)</dtguidance><prfruntime>1시간 30분</prfruntime></db></dbs>
                        """.formatted(day, day));
            } else {
                respond(request, 200, "<dbs><db><mt20id>PF2026</mt20id></db></dbs>");
            }
        });
        server.createContext("/prfplc", request -> respond(request, 200, """
                <dbs><db><mt10id>FC2026</mt10id><fcltynm>검증 공연장</fcltynm>
                <adres>서울특별시 성동구</adres><la>37.5455</la><lo>127.0560</lo></db></dbs>
                """));
        server.start();
        try {
            var kopis = new KopisImport(new KopisClient("http://127.0.0.1:" + server.getAddress().getPort(),
                    "sample+/="), importer, regions, 2);
            assertEquals(2, kopis.run());
            assertEquals(2, kopis.run());
            assertEquals(2, kopisSessionCount());
            assertEquals("https://example.org/show.jpg", database.queryForObject(
                    "SELECT poster_url FROM events WHERE source_type = 'KOPIS' AND title = '검증 공연'", String.class));
            fail.set(true);
            assertThrows(IllegalStateException.class, kopis::run);
            assertEquals(2, kopisSessionCount());
        } finally {
            server.stop(0);
        }
    }

    private int kopisSessionCount() {
        return database.queryForObject("""
                SELECT COUNT(*) FROM event_sessions s JOIN events e ON e.event_id = s.event_id
                WHERE e.source_type = 'KOPIS' AND s.status = 'ACTIVE'
                """, Integer.class);
    }

    private JsonNode recommend(String auth, OffsetDateTime time, String kind) throws Exception {
        var body = Map.of("contextType", "AFTER_WORK", "fatigueLevel", "MEDIUM", "transport", "WALK",
                "origin", Map.of("latitude", 35.26, "longitude", 129.20),
                "preferredCategories", List.of("RESTAURANT", kind), "visitAt", time, "maxStops", 2, "availableMinutes", 240);
        return json.readTree(mvc.perform(post("/api/v1/plan-requests").header("Authorization", auth)
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray());
    }

    private OffsetDateTime at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(SEOUL).toOffsetDateTime();
    }

    private String login() throws Exception {
        var credentials = Map.of("email", "event-" + UUID.randomUUID() + "@example.com", "password", "IntegrationTest123!");
        mvc.perform(post("/api/v1/auth/signup").contentType("application/json").content(json.writeValueAsString(Map.of(
                "email", credentials.get("email"), "password", credentials.get("password"), "nickname", "회차검증"))))
                .andExpect(status().isCreated());
        var token = json.readTree(mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(credentials)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).path("accessToken").asText();
        return "Bearer " + token;
    }

    private static void respond(HttpExchange request, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(UTF_8);
        request.sendResponseHeaders(status, bytes.length);
        try (var response = request.getResponseBody()) {
            response.write(bytes);
        }
    }
}
