package com.bbatdaeri.backend.place.mapper;

import com.bbatdaeri.backend.place.model.Place;
import com.bbatdaeri.backend.place.model.PlaceHours;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Optional;

@Mapper
public interface PlaceMapper {

    @Select("""
            SELECT place_id, name, category, latitude, longitude, verified_at
            FROM places
            WHERE place_id = #{placeId} AND is_active = TRUE
            """)
    Optional<Place> findActivePlace(@Param("placeId") String placeId);

    @Select("""
            SELECT weekday, service_date, start_minute, end_minute, last_entry_minute, is_closed
            FROM place_hours
            WHERE place_id = #{placeId}
            ORDER BY service_date, weekday, start_minute, hours_id
            """)
    List<PlaceHours> findHours(@Param("placeId") String placeId);
}
