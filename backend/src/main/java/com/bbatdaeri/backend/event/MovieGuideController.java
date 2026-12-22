package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.event.EventData.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

@RestController
public class MovieGuideController {
    static final String KOFA_SITE = "https://www.koreafilm.or.kr";
    static final String KOFA = KOFA_SITE + "/cinematheque/schedule";
    static final String MEGA = "https://www.megabox.co.kr/";
    private static final Venue KOFA_VENUE = new Venue(
            "kofa-cinematheque", "한국영상자료원 시네마테크KOFA", "KR_11440", 37.5774, 126.8899);
    private static final int DEFAULT_FILM_MINUTES = 110;
    public record Film(String title, String posterUrl, String url) {}
    public record Screening(LocalDate date, String time, String room, String title, String url) {}
    public record Guide(List<Film> films, List<Screening> screenings) {}

    private final EventImport eventImport;

    MovieGuideController() {
        this(null);
    }

    @Autowired
    public MovieGuideController(EventImport eventImport) {
        this.eventImport = eventImport;
    }

    @EventListener(ApplicationReadyEvent.class)
    void warmUpKofaSessions() {
        if (eventImport != null) {
            CompletableFuture.runAsync(this::guide);
        }
    }

    private record CachedGuide(Guide guide, Instant expires, Map<String, String> posters) {}

    private CachedGuide cached;

    @GetMapping(value = "/api/v1/movie-guide", params = "!date")
    public Guide guide() {
        return currentGuide().guide();
    }

    @GetMapping(value = "/api/v1/movie-guide", params = "date")
    public Map<String, String> posters(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        var snapshot = currentGuide();
        var movieUrls = snapshot.guide().screenings().stream()
                .filter(show -> show.date().equals(date))
                .map(Screening::url)
                .distinct()
                .toList();
        if (movieUrls.isEmpty()) return Map.of();

        try (var executor = Executors.newFixedThreadPool(Math.min(4, movieUrls.size()))) {
            var lookups = movieUrls.stream()
                    .map(url -> CompletableFuture.supplyAsync(() -> Map.entry(url,
                            snapshot.posters().computeIfAbsent(url, movieUrl -> poster(fetch(movieUrl)))), executor))
                    .toList();
            var posters = new HashMap<String, String>();
            for (var lookup : lookups) {
                var entry = lookup.join();
                if (!entry.getValue().isEmpty()) posters.put(entry.getKey(), entry.getValue());
            }
            return posters;
        }
    }

    private synchronized CachedGuide currentGuide() {
        if (cached != null && Instant.now().isBefore(cached.expires())) return cached;
        var films = chart(fetch(MEGA));
        var shows = schedule(fetch(KOFA), LocalDate.now(EventData.SEOUL));
        var expires = Instant.now().plusSeconds(films.isEmpty() || shows.isEmpty() ? 120 : 1800);
        cached = new CachedGuide(new Guide(films, shows), expires, new ConcurrentHashMap<>());
        if (eventImport != null && !shows.isEmpty()) {
            syncKofa(shows);
        }
        return cached;
    }

    private void syncKofa(List<Screening> shows) {
        try {
            var inputs = new ArrayList<Input>();
            for (var show : shows) {
                if (show.title() == null || show.title().isBlank()) continue;
                var start = show.date().atTime(LocalTime.parse(show.time())).atZone(EventData.SEOUL).toOffsetDateTime();
                String title = show.title().strip();
                if (title.length() > 160) title = title.substring(0, 160);
                String eventId = Integer.toHexString(title.hashCode());
                inputs.add(new Input(eventId, Kind.MOVIE, title, KOFA_VENUE, start,
                        start.plusMinutes(DEFAULT_FILM_MINUTES), show.url(), false));
            }
            if (!inputs.isEmpty()) {
                int saved = eventImport.kofa(inputs, LocalDateTime.now(ZoneOffset.UTC).plusHours(72));
                LoggerFactory.getLogger(MovieGuideController.class).info("KOFA 영화 회차 동기화 완료: {}건", saved);
            }
        } catch (Exception ex) {
            LoggerFactory.getLogger(MovieGuideController.class).warn("KOFA 영화 회차 동기화 실패: {}", ex.getMessage());
        }
    }

    static Document fetch(String url) {
        try {
            return Jsoup.connect(url).timeout(4500).maxBodySize(3000000).get();
        } catch (IOException e) {
            LoggerFactory.getLogger(MovieGuideController.class).warn("Movie guide unavailable: {} {}", url, e.getMessage());
            return Jsoup.parse("");
        }
    }

    static String poster(Document page) {
        var url = page.select("meta[property=og:image]").attr("abs:content");
        return url.startsWith(KOFA_SITE + "/upload/programMovieManage/") ? url : "";
    }

    static List<Film> chart(Document page) {
        var result = new LinkedHashMap<String, Film>();
        for (var row : page.select("li[name=li_boxoRankList]")) {
            var poster = row.selectFirst("img.poster[alt]");
            var id = row.select("[rpst-movie-no]").attr("rpst-movie-no");
            if (poster == null || !id.matches("[0-9]+") ||
                    !poster.attr("src").startsWith("https://img.megabox.co.kr/")) continue;
            result.putIfAbsent(id, new Film(poster.attr("alt"), poster.attr("src"),
                    MEGA + "movie-detail?rpstMovieNo=" + id));
        }
        return List.copyOf(result.values());
    }

    static List<Screening> schedule(Document page, LocalDate today) {
        var result = new ArrayList<Screening>();
        for (var month : page.select("dl.list-kofa-calendar-1")) {
            String label = month.select(".txt-month").text();
            if (!label.matches("[0-9]{1,2}월")) continue;
            for (var day : month.select("dl.list-day-1")) {
                String dayLabel = day.select(".txt-day").text();
                if (!dayLabel.matches("[0-9]{1,2}\\..")) continue;
                int m = Integer.parseInt(label.replace("월", ""));
                int d = Integer.parseInt(dayLabel.split("\\.")[0]);
                var ym = YearMonth.from(today).plusMonths(Math.floorMod(m - today.getMonthValue(), 12));
                if (m != ym.getMonthValue() || !ym.isValidDay(d)) continue;
                var date = ym.atDay(d);
                if (date.isBefore(today) || date.isAfter(today.plusDays(90))) continue;
                for (var row : day.select("ul.list-detail-1")) {
                    String time = row.select(".txt-time .icon-dot").text();
                    var film = row.selectFirst(".txt-detail .txt-1 a[href^=/movie/]");
                    if (film == null || !time.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) continue;
                    result.add(new Screening(date, time, row.select(".txt-room").text(),
                            film.text(), KOFA_SITE + film.attr("href")));
                }
            }
        }
        return List.copyOf(result);
    }
}
