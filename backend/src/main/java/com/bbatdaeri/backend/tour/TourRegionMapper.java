package com.bbatdaeri.backend.tour;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface TourRegionMapper {
    @Select("SELECT area_code, province_name, district_name FROM tour_regions")
    List<Region> findAll();

    @Insert("""
            <script>
            INSERT INTO tour_regions (area_code, province_name, district_name) VALUES
            <foreach collection="regions" item="region" separator=",">
                (#{region.areaCode}, #{region.provinceName}, #{region.districtName})
            </foreach>
            AS incoming
            ON DUPLICATE KEY UPDATE province_name = incoming.province_name, district_name = incoming.district_name
            </script>
            """)
    void upsert(@Param("regions") List<Region> regions);

    record Region(String areaCode, String provinceName, String districtName) {}
}
