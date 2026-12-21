package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.event.EventData.*;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface EventMapper {
    String COLUMNS = """
            SELECT s.session_id, e.kind, e.title, e.poster_url, p.place_id, p.name AS venue_name, p.area_code,
                   p.latitude, p.longitude, s.starts_at, s.ends_at, s.booking_url,
                   CASE WHEN s.status = 'CANCELED' THEN 'CANCELED'
                        WHEN s.status = 'STALE' OR NOT p.is_active THEN 'STALE'
                        WHEN UTC_TIMESTAMP(6) >= s.starts_at THEN 'STARTED'
                        WHEN UTC_TIMESTAMP(6) >= s.fresh_until THEN 'STALE'
                        ELSE 'ACTIVE' END AS status, e.booking_links AS booking_links_json
            FROM event_sessions s JOIN events e ON e.event_id = s.event_id
            JOIN places p ON p.place_id = s.venue_id
            """;

    @Insert("""
            INSERT INTO places (place_id, source_type, external_id, name, category, area_code,
                                latitude, longitude, expected_stay_min)
            VALUES (#{id}, #{source}, #{venue.id}, #{venue.name}, 'CULTURE', #{venue.areaCode},
                    #{venue.latitude}, #{venue.longitude}, 60) AS incoming
            ON DUPLICATE KEY UPDATE name = incoming.name, area_code = incoming.area_code,
                                    latitude = incoming.latitude, longitude = incoming.longitude
            """)
    void upsertVenue(@Param("id") String placeId, @Param("source") String source, @Param("venue") Venue venue);

    @Insert("""
            INSERT INTO events (event_id, source_type, external_id, kind, title, poster_url, booking_links)
            VALUES (#{id}, #{source}, #{externalId}, #{kind}, #{title}, #{posterUrl}, #{links}) AS incoming
            ON DUPLICATE KEY UPDATE title = incoming.title, poster_url = COALESCE(incoming.poster_url, events.poster_url),
                booking_links = incoming.booking_links
            """)
    void upsertEvent(@Param("id") String eventId, @Param("source") Source source, @Param("externalId") String externalId,
                     @Param("kind") Kind kind, @Param("title") String title, @Param("posterUrl") String posterUrl,
                     @Param("links") String links);

    @Insert("""
            INSERT INTO event_sessions (session_id, event_id, venue_id, starts_at, ends_at, fresh_until, status, booking_url)
            VALUES (#{id}, #{eventId}, #{venueId}, #{start}, #{end}, #{fresh}, #{status}, #{url}) AS incoming
            ON DUPLICATE KEY UPDATE ends_at = incoming.ends_at, fresh_until = incoming.fresh_until,
                                    status = incoming.status, booking_url = incoming.booking_url
            """)
    void upsertSession(@Param("id") String id, @Param("eventId") String eventId, @Param("venueId") String venueId,
                       @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                       @Param("fresh") LocalDateTime fresh, @Param("status") Status status, @Param("url") String bookingUrl);

    @Update("""
            UPDATE event_sessions SET status = #{status}
            WHERE event_id = #{eventId} AND status = 'ACTIVE' AND starts_at >= #{from} AND starts_at < #{until}
            """)
    void deactivateRange(@Param("eventId") String eventId, @Param("status") Status status,
                         @Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    @Select(COLUMNS + " WHERE s.session_id = #{id}")
    Session find(String id);

    @Select(COLUMNS + " WHERE s.session_id = #{id} FOR SHARE")
    Session lock(String id);

    @Select("""
            <script>
            """ + COLUMNS + """
            WHERE s.status = 'ACTIVE' AND s.fresh_until &gt; UTC_TIMESTAMP(6)
              AND s.starts_at &gt; UTC_TIMESTAMP(6) AND s.starts_at &gt;= #{from} AND s.starts_at &lt; #{until}
              AND p.is_active = TRUE
            <if test="area != null"> AND p.area_code = #{area}</if>
            <if test="kind != null"> AND e.kind = #{kind}</if>
            <if test="lat != null">
                AND p.latitude BETWEEN #{lat} - #{latRadius} AND #{lat} + #{latRadius}
                AND p.longitude BETWEEN #{lon} - #{lonRadius} AND #{lon} + #{lonRadius}
            </if>
            ORDER BY s.starts_at, s.session_id LIMIT #{limit}
            </script>
            """)
    List<Session> available(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until,
                            @Param("area") String area, @Param("kind") Kind kind, @Param("lat") Double latitude,
                            @Param("lon") Double longitude, @Param("latRadius") double latitudeRadius,
                            @Param("lonRadius") double longitudeRadius, @Param("limit") int limit);
}
