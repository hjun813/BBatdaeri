package com.bbatdaeri.backend.plan.mapper;

import com.bbatdaeri.backend.plan.dto.PlanDtos.*;
import com.bbatdaeri.backend.plan.model.PlanRows.*;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Mapper
public interface PlanMapper {
    String OWNED_REQUEST = """
            SELECT r.request_id, r.context_type, r.outcome, r.constraints_json, r.created_at,
                   r.draft_plan_id, r.draft_registered_at
            FROM plan_requests r JOIN planner_sessions s ON s.session_id = r.session_id
            WHERE r.request_id = #{id} AND s.user_id = #{userId} AND r.deleted_at IS NULL
            """;
    String PLAN_FIELDS = """
            SELECT plan_id, parent_plan_id, summary, total_min, extra_travel_min, return_travel_min,
                   estimated_home_at, estimated_cost,
                   CAST(NULLIF(constraints_snapshot->>'$.extraBudgetMinutes', 'null') AS UNSIGNED) AS extra_budget_minutes
            FROM plans WHERE request_id = #{requestId}
            """;

    @Select(OWNED_REQUEST)
    RequestRow find(@Param("userId") String userId, @Param("id") String id);

    @Select(OWNED_REQUEST + " FOR UPDATE")
    RequestRow lock(@Param("userId") String userId, @Param("id") String id);

    @Select("""
            <script>
            SELECT r.request_id, r.context_type, r.outcome, r.constraints_json, r.created_at,
                   r.draft_plan_id, r.draft_registered_at
            FROM plan_requests r JOIN planner_sessions s ON s.session_id = r.session_id
            LEFT JOIN plan_confirmations c ON c.request_id = r.request_id
            WHERE s.user_id = #{userId} AND r.deleted_at IS NULL
            <choose>
                <when test="state == 'DRAFT'"> AND c.request_id IS NULL AND r.draft_registered_at IS NOT NULL </when>
                <when test="state == 'CONFIRMED'"> AND c.request_id IS NOT NULL AND c.completed_at IS NULL </when>
                <when test="state == 'COMPLETED'"> AND c.completed_at IS NOT NULL </when>
                <otherwise> AND c.request_id IS NOT NULL </otherwise>
            </choose>
            <if test="cursor != null">
                AND (r.created_at &lt; #{cursor.createdAt}
                     OR (r.created_at = #{cursor.createdAt} AND r.request_id &lt; #{cursor.requestId}))
            </if>
            ORDER BY r.created_at DESC, r.request_id DESC LIMIT #{limit}
            </script>
            """)
    List<RequestRow> list(@Param("userId") String userId, @Param("state") String state,
                          @Param("cursor") RequestRow cursor, @Param("limit") int limit);

    @Insert("""
            INSERT INTO plan_requests (request_id, session_id, context_type, fatigue_level, area_code,
                                       target_at, constraints_json, outcome)
            VALUES (#{id}, #{sessionId}, #{context}, #{conditions.fatigueLevel}, #{conditions.areaCode},
                    #{targetAt}, #{json}, #{outcome})
            """)
    void insertRequest(@Param("id") String id, @Param("sessionId") String sessionId, @Param("context") Context context,
                       @Param("conditions") Conditions conditions, @Param("targetAt") LocalDateTime targetAt,
                       @Param("json") String json, @Param("outcome") Outcome outcome);

    @Update("""
            UPDATE plan_requests SET fatigue_level = #{conditions.fatigueLevel}, area_code = #{conditions.areaCode},
                target_at = #{targetAt}, constraints_json = #{json}, outcome = #{outcome} WHERE request_id = #{id}
            """)
    void updateRequest(@Param("id") String id, @Param("conditions") Conditions conditions,
                       @Param("targetAt") LocalDateTime targetAt, @Param("json") String json, @Param("outcome") Outcome outcome);

    @Update("UPDATE plan_requests SET deleted_at = UTC_TIMESTAMP(6) WHERE request_id = #{id}")
    void deleteRequest(String id);

    @Update("""
            UPDATE plan_requests SET draft_plan_id = #{planId},
                draft_registered_at = COALESCE(draft_registered_at, UTC_TIMESTAMP(6))
            WHERE request_id = #{id}
            """)
    void registerDraft(@Param("id") String id, @Param("planId") String planId);

    @Select(PLAN_FIELDS + " ORDER BY created_at DESC, plan_id DESC LIMIT 1")
    PlanRow latestPlan(String requestId);

    @Select(PLAN_FIELDS + " AND plan_id = #{planId}")
    PlanRow findPlan(@Param("requestId") String requestId, @Param("planId") String planId);

    @Select("SELECT constraints_snapshot FROM plans WHERE request_id = #{requestId} AND plan_id = #{planId}")
    String planConditions(@Param("requestId") String requestId, @Param("planId") String planId);

    @Select("""
            SELECT DISTINCT s.place_id FROM plan_steps s
            JOIN plans p ON p.plan_id = s.plan_id
            WHERE p.request_id = #{requestId} AND s.step_no = #{stepNo}
            """)
    Set<String> shownPlaces(@Param("requestId") String requestId, @Param("stepNo") int stepNo);

    @Insert("""
            INSERT INTO plans (plan_id, request_id, parent_plan_id, constraints_snapshot, summary, total_min,
                               extra_travel_min, return_travel_min, estimated_home_at, estimated_cost)
            VALUES (#{plan.planId}, #{requestId}, #{plan.parentPlanId}, #{conditions}, #{plan.summary}, #{plan.totalMinutes},
                    #{plan.extraTravelMinutes}, #{plan.returnTravelMinutes}, #{homeAt}, #{plan.estimatedCostKrw})
            """)
    void insertPlan(@Param("requestId") String requestId, @Param("plan") Plan plan,
                    @Param("conditions") String conditions, @Param("homeAt") LocalDateTime homeAt);

    @Insert("""
            INSERT INTO plan_steps (plan_id, step_no, place_id, arrive_at, leave_at,
                                    travel_min_from_prev, recommendation_reason, event_session_id, event_title)
            VALUES (#{planId}, #{step.stepNo}, #{step.placeId}, #{arriveAt}, #{leaveAt},
                    #{step.travelMinutesFromPrevious}, #{step.recommendationReason}, #{sessionId}, #{eventTitle})
            """)
    void insertStep(@Param("planId") String planId, @Param("step") Step step,
                    @Param("arriveAt") LocalDateTime arriveAt, @Param("leaveAt") LocalDateTime leaveAt,
                    @Param("sessionId") String sessionId, @Param("eventTitle") String eventTitle);

    @Select("""
            SELECT s.step_no, s.place_id, COALESCE(s.event_title, p.name) AS name,
                   CASE WHEN p.food_type = 'CAFE' THEN 'CAFE' ELSE p.category END AS category, p.latitude, p.longitude,
                   s.arrive_at, s.leave_at, s.travel_min_from_prev, s.recommendation_reason, s.event_session_id,
                   p.image_url
            FROM plan_steps s
            JOIN places p ON p.place_id = s.place_id
            WHERE s.plan_id = #{planId}
            ORDER BY s.step_no
            """)
    List<StepRow> steps(String planId);

    @Select("SELECT plan_id, confirmed_at, completed_at FROM plan_confirmations WHERE request_id = #{id}")
    ConfirmationRow confirmation(String id);

    @Insert("INSERT INTO plan_confirmations (request_id, plan_id) VALUES (#{id}, #{planId})")
    void insertConfirmation(@Param("id") String id, @Param("planId") String planId);

    @Update("""
            UPDATE plan_confirmations SET plan_id = #{planId}, confirmed_at = UTC_TIMESTAMP(6)
            WHERE request_id = #{id}
            """)
    void changeConfirmation(@Param("id") String id, @Param("planId") String planId);

    @Delete("DELETE FROM plan_confirmations WHERE request_id = #{id}")
    void deleteConfirmation(String id);

    @Update("UPDATE plan_confirmations SET completed_at = UTC_TIMESTAMP(6) WHERE request_id = #{id} AND completed_at IS NULL")
    void complete(String id);

    @Update("UPDATE plan_confirmations SET completed_at = NULL WHERE request_id = #{id}")
    void cancelCompletion(String id);

    @Select("""
            SELECT st.place_id
            FROM plan_steps st
            JOIN plans p ON p.plan_id = st.plan_id
            JOIN plan_requests r ON r.request_id = p.request_id
            JOIN planner_sessions s ON s.session_id = r.session_id
            WHERE s.user_id = #{userId}
              AND r.deleted_at IS NULL
              AND r.created_at >= UTC_TIMESTAMP(6) - INTERVAL #{days} DAY
            GROUP BY st.place_id
            ORDER BY MAX(r.created_at) DESC
            LIMIT 30
            """)
    List<String> recentPlaceIds(@Param("userId") String userId, @Param("days") int days);

    @Select("SELECT satisfaction, comment, submitted_at FROM plan_feedback WHERE request_id = #{id}")
    FeedbackRow feedback(String id);

    @Insert("INSERT INTO plan_feedback (request_id, satisfaction, comment) VALUES (#{id}, #{score}, #{comment})")
    void insertFeedback(@Param("id") String id, @Param("score") int score, @Param("comment") String comment);

    @Update("UPDATE plan_feedback SET satisfaction = #{score}, comment = #{comment} WHERE request_id = #{id}")
    void updateFeedback(@Param("id") String id, @Param("score") int score, @Param("comment") String comment);

    @Delete("DELETE FROM plan_feedback WHERE request_id = #{id}")
    int deleteFeedback(String id);

    @Select("""
            <script>
            SELECT place_id, name, category, latitude, longitude, expected_stay_min, source_type, food_type, image_url FROM places
            WHERE is_active = TRUE AND source_type NOT LIKE 'KAKAO%' AND LEFT(source_type, 6) &lt;&gt; 'EVENT_'
            <if test="area != null">AND area_code = #{area}</if>
            <if test="lat != null">AND latitude BETWEEN #{lat} - 0.15 AND #{lat} + 0.15</if>
            <if test="categories != null and !categories.isEmpty()">
                AND <foreach collection="categories" item="category" open="(" separator=" OR " close=")">
                    (category = #{category} OR food_type = #{category})
                </foreach>
            </if>
            <if test="avoid != null">
                AND category &lt;&gt; #{avoid} AND (food_type IS NULL OR food_type &lt;&gt; #{avoid})
            </if>
            <if test="excluded != null and !excluded.isEmpty()">
                AND place_id NOT IN
                <foreach collection="excluded" item="id" open="(" separator="," close=")">#{id}</foreach>
            </if>
            <if test="lat != null">
                ORDER BY POW(latitude - #{lat}, 2)
                    + POW(LEAST(ABS(longitude - #{lon}), 360 - ABS(longitude - #{lon})), 2)
                    * POW(COS(RADIANS(#{lat})), 2), place_id
            </if>
            <if test="lat == null">ORDER BY place_id</if>
            LIMIT 48
            </script>
            """)
    List<Candidate> candidates(@Param("area") String area, @Param("lat") Double latitude, @Param("lon") Double longitude,
                               @Param("categories") List<String> categories, @Param("avoid") Category avoid,
                               @Param("excluded") Set<String> excluded);

    @Select("SELECT place_id, name, category, latitude, longitude, expected_stay_min, source_type, food_type, image_url FROM places WHERE place_id = #{id} AND is_active = TRUE AND source_type NOT LIKE 'KAKAO%'")
    Candidate candidate(String id);

    @Select("SELECT area_code FROM places WHERE place_id = #{id} AND is_active = TRUE")
    String placeAreaCode(String id);

    @Select("""
            SELECT fingerprint, response_json FROM api_idempotency
            WHERE user_id = #{userId} AND operation = #{operation} AND request_key = #{key}
            """)
    IdempotencyRow idempotency(@Param("userId") String userId, @Param("operation") String operation, @Param("key") String key);

    @Insert("""
            INSERT INTO api_idempotency (user_id, operation, request_key, fingerprint, response_json)
            VALUES (#{userId}, #{operation}, #{key}, #{fingerprint}, #{response})
            """)
    void saveIdempotency(@Param("userId") String userId, @Param("operation") String operation, @Param("key") String key,
                         @Param("fingerprint") String fingerprint, @Param("response") String response);
}
