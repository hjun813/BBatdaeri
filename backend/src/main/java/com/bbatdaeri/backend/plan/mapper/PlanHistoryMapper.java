package com.bbatdaeri.backend.plan.mapper;

import com.bbatdaeri.backend.plan.dto.HistoryDtos.Speaker;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Context;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Outcome;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PlanHistoryMapper {
    @Select("""
            SELECT p.plan_id, p.parent_plan_id, p.summary, p.created_at, IFNULL(c.plan_id = p.plan_id, 0) AS confirmed
            FROM plans p LEFT JOIN plan_confirmations c ON c.request_id = p.request_id
            WHERE p.request_id = #{id} AND (#{cursor} IS NULL OR EXISTS (
                SELECT 1 FROM plans anchor
                WHERE anchor.request_id = p.request_id AND anchor.plan_id = #{cursor}
                  AND (p.created_at < anchor.created_at
                    OR (p.created_at = anchor.created_at AND p.plan_id < anchor.plan_id))
            ))
            ORDER BY p.created_at DESC, p.plan_id DESC LIMIT #{limit}
            """)
    List<VersionRow> versions(@Param("id") String requestId, @Param("cursor") String cursor, @Param("limit") int limit);

    @Insert("""
            INSERT INTO plan_messages (request_id, speaker, message_text, outcome, plan_id)
            VALUES (#{id}, 'USER', #{text}, NULL, NULL), (#{id}, 'ASSISTANT', #{answer}, #{outcome}, #{planId})
            """)
    void appendTurn(@Param("id") String requestId, @Param("text") String text,
                    @Param("answer") String answer, @Param("outcome") Outcome outcome, @Param("planId") String planId);

    @Select("""
            SELECT message_id, speaker, message_text, outcome, plan_id, created_at
            FROM plan_messages WHERE request_id = #{id} AND message_id > #{cursor}
            ORDER BY message_id LIMIT #{limit}
            """)
    List<ChatRow> messages(@Param("id") String requestId, @Param("cursor") long cursor, @Param("limit") int limit);

    @Select("""
            SELECT r.request_id, r.context_type, m.message_text, m.created_at
            FROM plan_requests r JOIN planner_sessions s ON s.session_id = r.session_id
            JOIN plan_messages m ON m.message_id = (
                SELECT MAX(last_message.message_id) FROM plan_messages last_message
                WHERE last_message.request_id = r.request_id
            )
            WHERE s.user_id = #{userId} AND r.deleted_at IS NULL
            ORDER BY m.message_id DESC LIMIT #{limit}
            """)
    List<ThreadRow> chats(@Param("userId") String userId, @Param("limit") int limit);

    @Select("""
            SELECT c.request_id, c.plan_id, p.summary, c.completed_at, f.satisfaction, f.comment, f.submitted_at
            FROM plan_confirmations c
            JOIN plan_requests r ON r.request_id = c.request_id
            JOIN planner_sessions s ON s.session_id = r.session_id
            JOIN plans p ON p.request_id = c.request_id AND p.plan_id = c.plan_id
            LEFT JOIN plan_feedback f ON f.request_id = c.request_id
            WHERE s.user_id = #{userId} AND r.deleted_at IS NULL
              AND c.completed_at >= #{start} AND c.completed_at < #{end}
            ORDER BY c.completed_at DESC, c.request_id DESC
            """)
    List<CalendarRow> month(@Param("userId") String userId, @Param("start") LocalDateTime fromUtc,
                           @Param("end") LocalDateTime untilUtc);

    @Delete("DELETE FROM plan_messages WHERE request_id = #{id}")
    void deleteMessages(String id);

    record VersionRow(String planId, String parentPlanId, String summary, LocalDateTime createdAt, boolean confirmed) {}
    record ChatRow(long messageId, Speaker role, String text, Outcome outcome, String planId, LocalDateTime createdAt) {}
    record ThreadRow(String requestId, Context contextType, String text, LocalDateTime updatedAt) {}
    record CalendarRow(String requestId, String planId, String summary, LocalDateTime completedAt, Integer satisfaction,
                       String comment, LocalDateTime submittedAt) {}
}
