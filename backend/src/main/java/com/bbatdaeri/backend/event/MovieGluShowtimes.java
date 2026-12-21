package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.event.EventData.Kind;
import com.bbatdaeri.backend.event.EventData.SessionInfo;
import com.bbatdaeri.backend.event.EventData.SessionView;
import com.bbatdaeri.backend.event.EventData.Status;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.bbatdaeri.backend.event.EventData.SEOUL;

@Component
class MovieGluShowtimes {
    private static final LocalTime SCHEDULE_BOUNDARY = LocalTime.of(3, 0);
    private static final DateTimeFormatter DEVICE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");
    private final RestClient http;
    private final String client;
    private final String key;
    private final String authorization;
    private final List<Cinema> cinemas;

    MovieGluShowtimes(@Value("${bbatdaeri.events.movieglu-url}") String url,
                      @Value("${bbatdaeri.events.movieglu-client}") String client,
                      @Value("${bbatdaeri.events.movieglu-api-key}") String key,
                      @Value("${bbatdaeri.events.movieglu-authorization}") String authorization,
                      @Value("${bbatdaeri.events.movieglu-territory}") String territory,
                      @Value("${bbatdaeri.events.movieglu-cinemas}") String cinemaList) {
        this.client = client;
        this.key = key;
        this.authorization = authorization;
        cinemas = Arrays.stream(cinemaList.split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).map(MovieGluShowtimes::cinema).distinct().toList();
        if (cinemas.size() > 5) {
            throw new IllegalArgumentException("BBATDAERI_MOVIEGLU_CINEMAS에는 극장을 최대 5곳 지정할 수 있습니다.");
        }
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        http = RestClient.builder().baseUrl(url).requestFactory(factory)
                .defaultHeader("client", client).defaultHeader("x-api-key", key)
                .defaultHeader("authorization", authorization).defaultHeader("territory", territory)
                .defaultHeader("api-version", "v200").build();
    }

    boolean enabled() {
        return !cinemas.isEmpty() || !client.isBlank() || !key.isBlank() || !authorization.isBlank();
    }

    List<SessionView> list(LocalDate date, String areaCode) {
        if (cinemas.isEmpty() || client.isBlank() || key.isBlank() || authorization.isBlank()) {
            throw ApiException.unavailable("영화 회차 공급처의 인증 정보와 극장 목록을 확인해 주세요.");
        }
        OffsetDateTime now = OffsetDateTime.now(SEOUL);
        if (date.isBefore(now.toLocalDate())) return List.of();

        var results = new ArrayList<SessionView>();
        for (Cinema cinema : cinemas) {
            if (areaCode == null || areaCode.equals(cinema.areaCode())) {
                results.addAll(listCinema(date, cinema, now));
            }
        }
        return results;
    }

    private List<SessionView> listCinema(LocalDate date, Cinema cinema, OffsetDateTime now) {
        JsonNode details = fetch("/cinemaDetails/", cinema.id(), null, now);
        if (details == null || !cinema.id().equals(details.path("cinema_id").asText())
                || details.path("cinema_name").asText().isBlank()
                || !details.path("lat").isNumber() || !details.path("lng").isNumber()
                || Math.abs(details.path("lat").asDouble()) > 90 || Math.abs(details.path("lng").asDouble()) > 180) {
            throw ApiException.unavailable("영화관 정보를 읽을 수 없습니다. 극장 ID와 이용 범위를 확인해 주세요.");
        }
        Map<String, SessionView> unique = new LinkedHashMap<>();
        if (date.isAfter(now.toLocalDate()) || now.toLocalTime().isBefore(SCHEDULE_BOUNDARY)) {
            append(unique, date.minusDays(1), date, cinema, details, now);
        }
        append(unique, date, date, cinema, details, now);
        return List.copyOf(unique.values());
    }

    private void append(Map<String, SessionView> results, LocalDate scheduleDate, LocalDate requestedDate,
                        Cinema cinema, JsonNode details, OffsetDateTime now) {
        JsonNode response = fetch("/cinemaShowTimes/", cinema.id(), scheduleDate, now);
        if (response == null) return;
        if (!response.path("films").isArray()) {
            throw ApiException.unavailable("영화 상영시간 응답을 읽을 수 없습니다.");
        }
        for (JsonNode film : response.path("films")) {
            String id = film.path("film_id").asText();
            String koreanTitle = film.path("other_titles").path("KO").asText("").strip();
            String title = koreanTitle.isEmpty() ? film.path("film_name").asText("").strip() : koreanTitle;
            String posterUrl = EventImport.safeUrl(
                    film.path("images").path("poster").path("1").path("medium").path("film_image").asText(""));
            if (!id.matches("[0-9]+") || title.isBlank()) continue;
            for (JsonNode format : film.path("showings")) {
                for (JsonNode time : format.path("times")) {
                    addShowing(results, scheduleDate, requestedDate, cinema, details, now, id, title, posterUrl, time);
                }
            }
        }
    }

    private void addShowing(Map<String, SessionView> results, LocalDate scheduleDate, LocalDate requestedDate,
                            Cinema cinema, JsonNode details, OffsetDateTime now, String filmId,
                            String title, String posterUrl, JsonNode time) {
        try {
            LocalTime startTime = LocalTime.parse(time.path("start_time").asText());
            LocalDate day = startTime.isBefore(SCHEDULE_BOUNDARY) ? scheduleDate.plusDays(1) : scheduleDate;
            OffsetDateTime start = day.atTime(startTime).atZone(SEOUL).toOffsetDateTime();
            if (!day.equals(requestedDate) || !start.isAfter(now)) return;
            LocalTime endTime = LocalTime.parse(time.path("end_time").asText());
            OffsetDateTime end = day.atTime(endTime).atZone(SEOUL).toOffsetDateTime();
            if (endTime.isBefore(startTime)) end = end.plusDays(1);
            Duration length = Duration.between(start, end);
            if (length.isZero() || length.compareTo(Duration.ofHours(12)) > 0) return;
            String venueId = "movieglu-" + cinema.id();
            String sessionId = venueId + "-" + filmId + "-" + start.toEpochSecond();
            results.putIfAbsent(sessionId, new SessionView(title, posterUrl, venueId, details.path("cinema_name").asText(),
                    cinema.areaCode(), details.path("lat").asDouble(), details.path("lng").asDouble(),
                    new SessionInfo(sessionId, Kind.MOVIE, start, end, null, Status.ACTIVE, List.of())));
        } catch (DateTimeParseException ignored) {
            // Incomplete supplier entries cannot be presented as reliable showtimes.
        }
    }

    private JsonNode fetch(String path, String cinemaId, LocalDate scheduleDate, OffsetDateTime now) {
        try {
            return http.get().uri(builder -> {
                builder.path(path).queryParam("cinema_id", cinemaId);
                if (scheduleDate != null) builder.queryParam("date", scheduleDate);
                return builder.build();
            }).header("device-datetime", DEVICE_TIME.format(now)).retrieve().body(JsonNode.class);
        } catch (RestClientException error) {
            throw ApiException.unavailable("영화 상영시간을 조회할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
    }

    private static Cinema cinema(String value) {
        String[] parts = value.split(":", -1);
        if (parts.length > 2 || !parts[0].matches("[0-9]{1,16}")
                || (parts.length == 2 && !parts[1].matches("[A-Z0-9_]{1,32}"))) {
            throw new IllegalArgumentException("MovieGlu 극장 목록은 숫자 ID 또는 ID:지역코드 형식이어야 합니다.");
        }
        return new Cinema(parts[0], parts.length == 2 ? parts[1] : null);
    }

    private record Cinema(String id, String areaCode) {}
}
