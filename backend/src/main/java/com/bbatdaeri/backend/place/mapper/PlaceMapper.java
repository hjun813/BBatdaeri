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
            SELECT p.place_id, p.name, p.category, p.food_type, p.area_code,
                   p.latitude, p.longitude, p.expected_stay_min, p.image_url,
                   tr.province_name, tr.district_name
            FROM places p
            LEFT JOIN tour_regions tr ON tr.area_code = p.area_code
            WHERE p.is_active = TRUE
            <if test="category != null and category != ''">
              AND (p.category = #{category} OR p.food_type = #{category})
            </if>
            <if test="areaCode != null and areaCode != ''">
              AND p.area_code = #{areaCode}
            </if>
            <if test="(areaCode == null or areaCode == '') and areaPrefix != null and areaPrefix != ''">
              <choose>
                <when test="areaPrefix == 'KR_11'">
                  AND (p.area_code LIKE 'KR_11%' OR p.area_code LIKE 'SEOUL_%')
                </when>
                <otherwise>
                  AND p.area_code LIKE CONCAT(#{areaPrefix}, '%')
                </otherwise>
              </choose>
            </if>
            <if test="query != null and query != ''">
              AND (p.name LIKE CONCAT('%', #{query}, '%')
                   OR p.area_code LIKE CONCAT('%', #{query}, '%')
                   OR tr.province_name LIKE CONCAT('%', #{query}, '%')
                   OR tr.district_name LIKE CONCAT('%', #{query}, '%'))
            </if>
            <choose>
              <when test="lat != null and lng != null">
                ORDER BY (p.image_url IS NULL) ASC,
                         (p.source_type = 'DEMO') ASC,
                         POW(p.latitude - #{lat}, 2)
                           + POW((p.longitude - #{lng}) * COS(RADIANS(#{lat})), 2) ASC,
                         p.place_id ASC
              </when>
              <otherwise>
                ORDER BY (p.image_url IS NULL) ASC, (p.source_type = 'DEMO') ASC, p.verified_at DESC, p.place_id ASC
              </otherwise>
            </choose>
            LIMIT #{limit}
            </script>
            """)
    List<PlaceSummaryResponse> searchPlaces(@Param("category") String category,
                                            @Param("areaCode") String areaCode,
                                            @Param("areaPrefix") String areaPrefix,
                                            @Param("query") String query,
                                            @Param("lat") Double lat,
                                            @Param("lng") Double lng,
                                            @Param("limit") int limit);

    @Select("""
            SELECT p.area_code, tr.province_name, tr.district_name
            FROM places p
            LEFT JOIN tour_regions tr ON tr.area_code = p.area_code
            WHERE p.is_active = TRUE
              AND p.area_code IS NOT NULL AND p.area_code <> ''
              AND p.latitude BETWEEN #{lat} - 0.35 AND #{lat} + 0.35
              AND p.longitude BETWEEN #{lng} - 0.35 AND #{lng} + 0.35
            ORDER BY POW(p.latitude - #{lat}, 2)
                     + POW((p.longitude - #{lng}) * COS(RADIANS(#{lat})), 2) ASC,
                     p.place_id ASC
            LIMIT 1
            """)
    RegionRow findNearestRegion(@Param("lat") double lat, @Param("lng") double lng);

    record RegionRow(String areaCode, String provinceName, String districtName) {}

    @Select("SELECT COUNT(*) FROM places WHERE is_active = TRUE AND LEFT(source_type, 6) <> 'EVENT_'")
    long countActiveNonEventPlaces();
}
