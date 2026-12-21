package com.bbatdaeri.backend.tour;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TourPlaceMapper {
    @Insert("""
            <script>
            INSERT INTO places (place_id, source_type, external_id, name, category, area_code,
                                latitude, longitude, expected_stay_min, source_updated_at, food_type, image_url)
            VALUES
            <foreach collection="places" item="place" separator=",">
                (#{place.placeId}, 'TOUR_API', #{place.externalId}, #{place.name}, #{place.category}, #{place.areaCode},
                 #{place.latitude}, #{place.longitude}, #{place.stayMinutes}, #{place.updatedAt}, #{place.foodType}, #{place.imageUrl})
            </foreach>
            AS incoming
            ON DUPLICATE KEY UPDATE
                name = IF(places.source_updated_at IS NULL OR incoming.source_updated_at &gt;= places.source_updated_at, incoming.name, places.name),
                category = IF(places.source_updated_at IS NULL OR incoming.source_updated_at &gt;= places.source_updated_at, incoming.category, places.category),
                area_code = IF(places.source_updated_at IS NULL OR incoming.source_updated_at &gt;= places.source_updated_at, COALESCE(incoming.area_code, places.area_code), places.area_code),
                latitude = IF(places.source_updated_at IS NULL OR incoming.source_updated_at &gt;= places.source_updated_at, incoming.latitude, places.latitude),
                longitude = IF(places.source_updated_at IS NULL OR incoming.source_updated_at &gt;= places.source_updated_at, incoming.longitude, places.longitude),
                food_type = IF(places.source_updated_at IS NULL OR places.food_type IS NULL
                    OR incoming.source_updated_at &gt;= places.source_updated_at,
                    COALESCE(incoming.food_type, places.food_type), places.food_type),
                image_url = COALESCE(incoming.image_url, places.image_url),
                source_updated_at = IF(places.source_updated_at IS NULL OR incoming.source_updated_at &gt;= places.source_updated_at,
                                       incoming.source_updated_at, places.source_updated_at)
            </script>
            """)
    void upsertPage(@Param("places") List<TourPlace> places);
}
