package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.error.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.bbatdaeri.backend.event.EventData.SEOUL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MovieGluShowtimesTest {
    @Test
    void showsLiveMoviesOnTheirCalendarDateAndLeavesPerformancesAlone() throws Exception {
        LocalDate date = LocalDate.now(SEOUL).plusDays(2);
        AtomicInteger calls = new AtomicInteger();
        var supplier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        supplier.createContext("/", request -> {
            calls.incrementAndGet();
            try (request) {
                if (!"GET".equals(request.getRequestMethod())
                        || !"test-client".equals(request.getRequestHeaders().getFirst("client"))
                        || !"test-key".equals(request.getRequestHeaders().getFirst("x-api-key"))
                        || !"Basic test".equals(request.getRequestHeaders().getFirst("authorization"))
                        || !"KR".equals(request.getRequestHeaders().getFirst("territory"))
                        || !"v200".equals(request.getRequestHeaders().getFirst("api-version"))
                        || request.getRequestHeaders().getFirst("device-datetime") == null) {
                    request.sendResponseHeaders(401, -1);
                    return;
                }
                String query = request.getRequestURI().getQuery();
                if (request.getRequestURI().getPath().equals("/cinemaDetails/") && query.equals("cinema_id=7")) {
                    send(request, """
                            {"cinema_id":7,"cinema_name":"검증 극장","lat":37.5,"lng":127.0}
                            """);
                } else if (request.getRequestURI().getPath().equals("/cinemaShowTimes/")) {
                    String times = query.equals("cinema_id=7&date=" + date.minusDays(1))
                            ? """
                              [{"start_time":"01:00","end_time":"02:40"},{"start_time":"20:00","end_time":"22:00"}]
                              """
                            : """
                              [{"start_time":"23:00","end_time":"01:10"},{"start_time":"01:00","end_time":"02:40"},
                               {"start_time":"16:00"}]
                              """;
                    send(request, """
                            {"films":[{"film_id":8,"film_name":"English Title","other_titles":{"KO":"검증 영화"},
                              "showings":{"Standard":{"times":%s}}}]}
                            """.formatted(times));
                } else {
                    request.sendResponseHeaders(404, -1);
                }
            }
        });
        supplier.start();
        try {
            var movies = new MovieGluShowtimes("http://127.0.0.1:" + supplier.getAddress().getPort(),
                    "test-client", "test-key", "Basic test", "KR", "7:SEOUL_SEONGDONG");
            var mvc = MockMvcBuilders.standaloneSetup(new EventController(emptyEventMapper(), movies)).build();
            mvc.perform(get("/api/v1/event-sessions").param("date", date.toString()).param("kind", "MOVIE")
                            .param("areaCode", "SEOUL_SEONGDONG"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].title").value("검증 영화"))
                    .andExpect(jsonPath("$[0].venueName").value("검증 극장"))
                    .andExpect(jsonPath("$[0].session.kind").value("MOVIE"))
                    .andExpect(jsonPath("$[0].session.startsAt").isNotEmpty());
            var sessions = movies.list(date, null);
            assertEquals(date + "T01:00:00+09:00", sessions.get(0).session().startsAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            assertEquals(date.plusDays(1) + "T01:10:00+09:00", sessions.get(1).session().endsAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            mvc.perform(get("/api/v1/event-sessions").param("date", date.toString()).param("kind", "PERFORMANCE"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/v1/event-sessions").param("date", date.toString()).param("kind", "MOVIE")
                            .param("areaCode", "SEOUL_JONGNO"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            assertEquals(6, calls.get());
        } finally {
            supplier.stop(0);
        }
    }

    @Test
    void fallsBackToDefaultTitleAndHandlesNoContentShowtimes() throws Exception {
        LocalDate date = LocalDate.now(SEOUL).plusDays(2);
        var supplier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        supplier.createContext("/", request -> {
            try (request) {
                String path = request.getRequestURI().getPath();
                String query = request.getRequestURI().getQuery();
                if (path.equals("/cinemaDetails/")) {
                    send(request, """
                            {"cinema_id":9,"cinema_name":"테스트 극장","lat":37.50,"lng":127.03}
                            """);
                } else if (path.equals("/cinemaShowTimes/") && query.endsWith(date.minusDays(1).toString())) {
                    request.sendResponseHeaders(204, -1);
                } else {
                    send(request, """
                            {"films":[{"film_id":12,"film_name":"Fallback Title","other_titles":{"KO":"   "},
                              "showings":{"Standard":{"times":[{"start_time":"19:30","end_time":"21:20"}]}}}]}
                            """);
                }
            }
        });
        supplier.start();
        try {
            var movies = new MovieGluShowtimes("http://127.0.0.1:" + supplier.getAddress().getPort(),
                    "test-client", "test-key", "Basic test", "KR", "9");
            var sessions = movies.list(date, null);
            assertEquals(1, sessions.size());
            assertEquals("Fallback Title", sessions.get(0).title());
        } finally {
            supplier.stop(0);
        }
    }

    @Test
    void validatesConfigurationAndDisabledState() {
        var disabled = new MovieGluShowtimes("https://api-gate2.movieglu.com", "", "", "", "KR", "");
        assertFalse(disabled.enabled());

        var partial = new MovieGluShowtimes("https://api-gate2.movieglu.com", "only-client", "", "", "KR", "");
        assertTrue(partial.enabled());
        assertThrows(ApiException.class, () -> partial.list(LocalDate.now(SEOUL).plusDays(1), null));
    }

    private static EventMapper emptyEventMapper() {
        return (EventMapper) Proxy.newProxyInstance(
                EventMapper.class.getClassLoader(),
                new Class<?>[]{EventMapper.class},
                (proxy, method, args) -> "available".equals(method.getName()) ? List.of() : null);
    }

    private static void send(com.sun.net.httpserver.HttpExchange request, String json) throws IOException {
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        request.getResponseHeaders().set("Content-Type", "application/json");
        request.sendResponseHeaders(200, payload.length);
        request.getResponseBody().write(payload);
    }
}
