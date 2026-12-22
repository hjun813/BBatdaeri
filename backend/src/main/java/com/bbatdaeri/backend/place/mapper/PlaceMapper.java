package com.bbatdaeri.backend.place.mapper;

import com.bbatdaeri.backend.place.dto.PlaceSummaryResponse;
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

    @Select("""
            <script>
            SELECT place_id, name, category, food_type, area_code, latitude, longitude, expected_stay_min, image_url
            FROM places
            WHERE is_active = TRUE
            <if test="category != null and category != ''">
              AND (category = #{category} OR food_type = #{category})
            </if>
            <if test="areaCode != null and areaCode != ''">
              AND area_code = #{areaCode}
            </if>
            <if test="query != null and query != ''">
              AND (name LIKE CONCAT('%', #{query}, '%') OR area_code LIKE CONCAT('%', #{query}, '%'))
            </if>
            ORDER BY (image_url IS NULL) ASC, (source_type = 'DEMO') ASC, verified_at DESC, place_id ASC
            LIMIT #{limit}
            </script>
            """)
    List<PlaceSummaryResponse> searchPlaces(@Param("category") String category,
                                            @Param("areaCode") String areaCode,
                                            @Param("query") String query,
                                            @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM places WHERE is_active = TRUE AND LEFT(source_type, 6) <> 'EVENT_'")
    long countActiveNonEventPlaces();
}
