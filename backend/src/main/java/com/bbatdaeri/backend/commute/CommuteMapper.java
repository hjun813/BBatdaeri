package com.bbatdaeri.backend.commute;

import com.bbatdaeri.backend.commute.CommuteDtos.Station;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Category;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Transport;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface CommuteMapper {
    String STATION_COLUMNS = "station_id, name, line_name, operator_name, latitude, longitude";

    @Select("SELECT " + STATION_COLUMNS + """
             FROM stations
            WHERE LOCATE(#{query}, name) > 0
            ORDER BY NOT (name = #{query} OR name = CONCAT(#{query}, '역')),
                     LOCATE(#{query}, name), name, line_name, station_id
            LIMIT #{limit}
            """)
    List<Station> search(@Param("query") String query, @Param("limit") int limit);

    @Select("SELECT " + STATION_COLUMNS + " FROM stations WHERE station_id = #{id}")
    Station station(String id);

    @Select("SELECT work_station_id, home_station_id, transport, avoid_category FROM user_commutes WHERE user_id = #{id}")
    CommuteRow find(String id);

    @Insert("""
            INSERT INTO user_commutes (user_id, work_station_id, home_station_id, transport, avoid_category)
            VALUES (#{userId}, #{row.workStationId}, #{row.homeStationId}, #{row.transport}, #{row.avoidCategory}) AS incoming
            ON DUPLICATE KEY UPDATE work_station_id = incoming.work_station_id, home_station_id = incoming.home_station_id,
                transport = incoming.transport, avoid_category = incoming.avoid_category
            """)
    void save(@Param("userId") String userId, @Param("row") CommuteRow row);

    @Delete("DELETE FROM user_commutes WHERE user_id = #{id}")
    void delete(String id);

    record CommuteRow(String workStationId, String homeStationId, Transport transport, Category avoidCategory) {}
}
