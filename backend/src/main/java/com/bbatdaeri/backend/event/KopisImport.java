package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.event.EventData.*;
import com.bbatdaeri.backend.event.EventImport.PerformanceUpdate;
import com.bbatdaeri.backend.tour.TourRegionResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

import static com.bbatdaeri.backend.event.EventData.*;
import static com.bbatdaeri.backend.event.KopisClient.value;

@Service
class KopisImport {
    private static final Logger log = LoggerFactory.getLogger(KopisImport.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("uuuu.MM.dd");
    private final KopisClient client;
    private final EventImport store;
    private final TourRegionResolver regions;
    private final int days;

    KopisImport(KopisClient client, EventImport store, TourRegionResolver regions,
                @Value("${bbatdaeri.events.kopis-days}") int days) {
        this.client = client;
        this.store = store;
        this.regions = regions;
        this.days = days;
    }

    int run() {
        if (days < 1 || days > 31) {
            throw new IllegalArgumentException("BBATDAERI_KOPIS_DAYS는 1~31이어야 합니다.");
        }
        var today = LocalDate.now(SEOUL);
        var until = today.plusDays(days);
        var updates = collect(today, until);
        return store.kopis(updates, utc(today.atStartOfDay(SEOUL).toOffsetDateTime()),
                utc(until.atStartOfDay(SEOUL).toOffsetDateTime()), LocalDateTime.now(ZoneOffset.UTC).plusHours(72));
    }

    private List<PerformanceUpdate> collect(LocalDate today, LocalDate until) {
        List<PerformanceUpdate> results = new ArrayList<>();
        Map<String, Venue> venues = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (int page = 1; page <= 999; page++) {
            var rows = client.list(today, until.minusDays(1), page);
            int before = seen.size();
            for (var row : rows) {
                String id = value(row, "mt20id");
                if (id.isEmpty()) {
                    throw new IllegalStateException("공연 목록에 ID가 없는 항목이 있습니다.");
                }
                if (seen.add(id)) {
                    try {
                        results.add(performance(id, client.details(id), today, until, venues));
                    } catch (KopisClient.ItemUnavailable unavailable) {
                        log.warn("KOPIS 공연 {} 갱신 건너뜀. {}", id, unavailable.getMessage());
                    }
                }
            }
            if (rows.size() < KopisClient.PAGE_SIZE) {
                return results;
            }
            if (seen.size() == before) {
                break;
            }
        }
        throw new IllegalStateException("KOPIS 전체 페이지를 확인할 수 없습니다.");
    }

    static List<BookingLink> bookingLinks(Element show) {
        var links = new LinkedHashMap<String, BookingLink>();
        var urls = show.getElementsByTagName("relateurl");
        for (int i = 0; i < urls.getLength(); i++) {
            var node = urls.item(i);
            String url = EventImport.safeUrl(node.getTextContent().strip());
            if (url == null) continue;
            String name = value((Element) node.getParentNode(), "relatenm");
            if (name.isBlank()) name = java.net.URI.create(url).getHost();
            links.putIfAbsent(url, new BookingLink(name, url));
        }
        return List.copyOf(links.values());
    }

    private PerformanceUpdate performance(String id, Element show, LocalDate today, LocalDate until,
                                          Map<String, Venue> venues) {
        if (!id.equals(value(show, "mt20id"))) {
            throw new IllegalStateException("조회한 공연 ID가 KOPIS 응답과 다릅니다.");
        }
        var links = bookingLinks(show);
        String poster = value(show, "poster").replaceFirst("^http://", "https://");
        String state = value(show, "prfstate");
        if (state.contains("취소")) {
            return new PerformanceUpdate(id, true, List.of(), links);
        }
        String venueId = value(show, "mt10id");
        int runtime = KopisSchedule.minutes(value(show, "prfruntime"));
        var schedule = KopisSchedule.parse(value(show, "dtguidance"));
        List<Input> sessions = new ArrayList<>();
        if (!(state.equals("공연중") || state.equals("공연예정")) || venueId.isEmpty()
                || runtime < 1 || runtime > 720 || schedule.isEmpty()) {
            return new PerformanceUpdate(id, false, sessions, links);
        }
        var venue = venues.computeIfAbsent(venueId, this::venue);
        if (venue.latitude() == null || venue.longitude() == null) {
            return new PerformanceUpdate(id, false, sessions, links);
        }
        try {
            LocalDate from = LocalDate.parse(value(show, "prfpdfrom"), DAY);
            LocalDate last = LocalDate.parse(value(show, "prfpdto"), DAY);
            String url = links.isEmpty() ? null : links.getFirst().url();
            String title = value(show, "prfnm");
            Venue hall = hall(show, venue);
            for (LocalDate date = from.isAfter(today) ? from : today; date.isBefore(until) && !date.isAfter(last); date = date.plusDays(1)) {
                var times = schedule.get(date.getDayOfWeek());
                if (times != null) {
                    for (var time : times) {
                        var start = date.atTime(time).atZone(SEOUL).toOffsetDateTime();
                        sessions.add(new Input(id, Kind.PERFORMANCE, title, poster, hall, start, start.plusMinutes(runtime), url, false));
                    }
                }
            }
        } catch (DateTimeParseException invalidProviderDate) {
            // Leave the previous occurrences unavailable until the source has a clear schedule again.
        }
        return new PerformanceUpdate(id, false, sessions, links);
    }

    private Venue hall(Element show, Venue venue) {
        String id = value(show, "mt13id");
        String name = value(show, "fcltynm");
        return id.isBlank() || name.isBlank() ? venue
                : new Venue(id, name, venue.areaCode(), venue.latitude(), venue.longitude());
    }

    private Venue venue(String id) {
        var venue = client.venue(id);
        if (!id.equals(value(venue, "mt10id"))) {
            throw new IllegalStateException("조회한 시설 ID가 KOPIS 응답과 다릅니다.");
        }
        var area = regions.resolve(value(venue, "adres"), null);
        try {
            return new Venue(id, value(venue, "fcltynm"), area,
                    Double.valueOf(value(venue, "la")), Double.valueOf(value(venue, "lo")));
        } catch (NumberFormatException noCoordinates) {
            return new Venue(id, value(venue, "fcltynm"), area, null, null);
        }
    }
}
