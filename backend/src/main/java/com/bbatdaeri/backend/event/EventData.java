package com.bbatdaeri.backend.event;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

public final class EventData {
    private EventData() {}

    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public enum Kind { MOVIE, PERFORMANCE }
    public enum Status { ACTIVE, CANCELED, STALE, STARTED }
    enum Source { CURATED, KOPIS }

    public record Session(String sessionId, Kind kind, String title, String placeId, String venueName,
                          String areaCode, double latitude, double longitude, LocalDateTime startsAt,
                          LocalDateTime endsAt, String bookingUrl, Status status) {
        public SessionInfo info() {
            return new SessionInfo(sessionId, kind, local(startsAt), local(endsAt), bookingUrl, status);
        }
    }

    public record SessionInfo(String sessionId, Kind kind, OffsetDateTime startsAt, OffsetDateTime endsAt,
                              String bookingUrl, Status status) {}

    public record SessionView(String title, String placeId, String venueName, String areaCode,
                              double latitude, double longitude, SessionInfo session) {}

    record Venue(String id, String name, String areaCode, Double latitude, Double longitude) {}
    record Input(String eventId, Kind kind, String title, Venue venue, OffsetDateTime startsAt,
                 OffsetDateTime endsAt, String bookingUrl, boolean canceled) {}

    public static OffsetDateTime local(LocalDateTime value) {
        return value.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    public static LocalDateTime utc(OffsetDateTime value) {
        return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
