package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.event.EventData.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.bbatdaeri.backend.event.EventData.utc;
import static java.nio.charset.StandardCharsets.UTF_8;

@Service
class EventImport {
    private final EventMapper events;
    private final ObjectMapper json;

    EventImport(EventMapper events, ObjectMapper json) {
        this.events = events;
        this.json = json;
    }

    @Transactional
    public int curated(Path path) {
        try (var file = Files.newBufferedReader(path, UTF_8)) {
            List<Input> entries = json.readerFor(new TypeReference<List<Input>>() {}).readValue(file);
            if (entries == null || entries.stream().anyMatch(input -> !valid(input))) {
                throw new IllegalArgumentException("회차 파일에 날짜, 장소 또는 제목이 올바르지 않은 행이 있습니다.");
            }
            for (var entry : entries) {
                write(Source.CURATED, entry, utc(entry.startsAt()), null);
            }
            return entries.size();
        } catch (IOException exception) {
            throw new IllegalArgumentException("회차 JSON 파일을 읽을 수 없습니다.");
        }
    }

    @Transactional
    public int kofa(List<Input> entries, LocalDateTime fresh) {
        int count = 0;
        for (var entry : entries) {
            if (valid(entry)) {
                write(Source.KOFA, entry, fresh, null);
                count++;
            }
        }
        return count;
    }

    @Transactional
    public int kopis(List<PerformanceUpdate> updates, LocalDateTime from, LocalDateTime until, LocalDateTime fresh) {
        int count = 0;
        for (var update : updates) {
            events.deactivateRange(eventId(Source.KOPIS, update.eventId()),
                    update.canceled() ? Status.CANCELED : Status.STALE, from, until);
            String links = json.valueToTree(update.links()).toString();
            for (var entry : update.sessions()) {
                if (valid(entry)) {
                    write(Source.KOPIS, entry, fresh, links);
                    count++;
                }
            }
        }
        return count;
    }

    private void write(Source source, Input entry, LocalDateTime fresh, String links) {
        String external = externalId(entry.kind(), entry.eventId());
        String event = eventId(source, external);
        String venue = id("venue", source + ":" + entry.venue().id());
        var start = utc(entry.startsAt());
        var end = utc(entry.endsAt());
        events.upsertVenue(venue, "EVENT_" + source, entry.venue());
        events.upsertEvent(event, source, external, entry.kind(), entry.title(), safeUrl(entry.posterUrl()), links);
        events.upsertSession(id("session", event + ":" + venue + ":" + start), event, venue,
                start, end, fresh, entry.canceled() ? Status.CANCELED : Status.ACTIVE, entry.bookingUrl());
    }

    private static boolean valid(Input entry) {
        if (entry == null || entry.kind() == null || !within(entry.eventId(), 100) || !within(entry.title(), 160)
                || entry.venue() == null || entry.startsAt() == null || entry.endsAt() == null) {
            return false;
        }
        var venue = entry.venue();
        var start = utc(entry.startsAt());
        var end = utc(entry.endsAt());
        return within(venue.id(), 128) && within(venue.name(), 160)
                && (venue.areaCode() == null || venue.areaCode().matches("[A-Z0-9_]{1,32}"))
                && between(venue.latitude(), -90, 90) && between(venue.longitude(), -180, 180)
                && start.getYear() >= 1001 && start.getYear() <= 9998
                && start.equals(start.truncatedTo(ChronoUnit.MINUTES)) && end.equals(end.truncatedTo(ChronoUnit.MINUTES))
                && end.isAfter(start) && !end.isAfter(start.plusHours(12))
                && (entry.bookingUrl() == null || safeUrl(entry.bookingUrl()) != null);
    }

    private static boolean within(String value, int max) {
        return value != null && !value.isBlank() && value.equals(value.strip()) && value.length() <= max;
    }

    private static boolean between(Double value, int min, int max) {
        return value != null && value >= min && value <= max;
    }

    static String safeUrl(String value) {
        if (value == null || value.isBlank() || value.length() > 1024) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            return (Objects.equals("https", uri.getScheme()) || Objects.equals("http", uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null ? value : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String externalId(Kind kind, String external) {
        return kind + ":" + external;
    }

    private static String eventId(Source source, String external) {
        return id("event", source + ":" + external);
    }

    private static String id(String type, String value) {
        return type + "-" + UUID.nameUUIDFromBytes(value.getBytes(UTF_8));
    }

    record PerformanceUpdate(String id, boolean canceled, List<Input> sessions, List<BookingLink> links) {
        String eventId() {
            return externalId(Kind.PERFORMANCE, id);
        }
    }
}
