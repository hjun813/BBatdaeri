package com.bbatdaeri.backend.event;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.*;
import java.util.*;

@RestController
public class MovieGuideController {
    static final String KOFA = "https://www.koreafilm.or.kr/cinematheque/schedule";
    static final String MEGA = "https://www.megabox.co.kr/";
    public record Film(String title, String posterUrl, String url) {}
    public record Screening(LocalDate date, String time, String room, String title, String url) {}
    public record Guide(List<Film> films, List<Screening> screenings) {}

    private Guide cached;
    private Instant expires = Instant.MIN;

    @GetMapping("/api/v1/movie-guide")
    public synchronized Guide guide() {
        if (Instant.now().isBefore(expires)) return cached;
        var films = chart(fetch(MEGA));
        var shows = schedule(fetch(KOFA), LocalDate.now(EventData.SEOUL));
        cached = new Guide(films, shows);
        expires = Instant.now().plusSeconds(films.isEmpty() || shows.isEmpty() ? 120 : 1800);
        return cached;
    }

    static Document fetch(String url) {
        try {
            return Jsoup.connect(url).timeout(4500).maxBodySize(3000000).get();
        } catch (IOException e) {
            LoggerFactory.getLogger(MovieGuideController.class).warn("Movie guide unavailable: {} {}", url, e.getMessage());
            return Jsoup.parse("");
        }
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
                            film.text(), "https://www.koreafilm.or.kr" + film.attr("href")));
                }
            }
        }
        return List.copyOf(result);
    }
}
