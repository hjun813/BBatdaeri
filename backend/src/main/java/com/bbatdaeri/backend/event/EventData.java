package com.bbatdaeri.backend.event;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.util.List;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

public final class EventData {
    private EventData() {}

    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public enum Kind { MOVIE, PERFORMANCE }
    public enum Status { ACTIVE, CANCELED, STALE, STARTED }
    enum Source { CURATED, KOPIS, KOFA }

    public record Session(String sessionId, Kind kind, String title, String posterUrl, String placeId, String venueName,
                          String areaCode, double latitude, double longitude, LocalDateTime startsAt,
                          LocalDateTime endsAt, String bookingUrl, Status status, String bookingLinksJson) {
        private static final ObjectReader LINKS = new ObjectMapper().readerFor(new TypeReference<List<BookingLink>>() {});

        public List<BookingLink> bookingLinks() {
            if (bookingLinksJson == null) return List.of();
            try {
                return LINKS.readValue(bookingLinksJson);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException("Invalid booking links", ex);
            }
        }

        public SessionInfo info() {
            return new SessionInfo(sessionId, kind, local(startsAt), local(endsAt), bookingUrl, status, bookingLinks());
        }
    }

    public record SessionInfo(String sessionId, Kind kind, OffsetDateTime startsAt, OffsetDateTime endsAt,
                              String bookingUrl, Status status, List<BookingLink> bookingLinks) {}

    public record BookingLink(String name, String url) {}

    public record SessionView(String title, String posterUrl, String placeId, String venueName, String areaCode,
                              double latitude, double longitude, SessionInfo session) {
        public SessionView(String title, String placeId, String venueName, String areaCode,
                           double latitude, double longitude, SessionInfo session) {
            this(title, null, placeId, venueName, areaCode, latitude, longitude, session);
        }
    }

    record Venue(String id, String name, String areaCode, Double latitude, Double longitude) {}
    record Input(String eventId, Kind kind, String title, String posterUrl, Venue venue, OffsetDateTime startsAt,
                 OffsetDateTime endsAt, String bookingUrl, boolean canceled) {
        Input(String eventId, Kind kind, String title, Venue venue, OffsetDateTime startsAt,
              OffsetDateTime endsAt, String bookingUrl, boolean canceled) {
            this(eventId, kind, title, null, venue, startsAt, endsAt, bookingUrl, canceled);
        }
    }

    public static OffsetDateTime local(LocalDateTime value) {
        return value.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    public static LocalDateTime utc(OffsetDateTime value) {
        return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
