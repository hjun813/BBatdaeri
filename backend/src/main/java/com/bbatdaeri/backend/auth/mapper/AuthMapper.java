package com.bbatdaeri.backend.auth.mapper;

import com.bbatdaeri.backend.auth.model.Account;
import com.bbatdaeri.backend.auth.model.LoginSession;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface AuthMapper {
    @Select("SELECT key_hex FROM api_signing_key WHERE key_id = 1")
    String signingKey();

    @Insert("INSERT INTO users (user_id, email, password_hash, nickname) VALUES (#{id}, #{email}, #{hash}, #{nickname})")
    void insertUser(@Param("id") String id, @Param("email") String email,
                    @Param("hash") String hash, @Param("nickname") String nickname);

    @Select("SELECT user_id, email, password_hash, nickname FROM users WHERE email = #{email} AND deleted_at IS NULL")
    Account findByEmail(String email);

    @Select("SELECT user_id, email, password_hash, nickname FROM users WHERE user_id = #{id} AND deleted_at IS NULL FOR UPDATE")
    Account lockAccount(String id);

    @Select("SELECT user_id, email, password_hash, nickname FROM users WHERE user_id = #{id} AND deleted_at IS NULL")
    Account findAccount(String id);

    @Update("UPDATE users SET nickname = #{nickname} WHERE user_id = #{id} AND deleted_at IS NULL")
    int updateNickname(@Param("id") String id, @Param("nickname") String nickname);

    @Update("""
            UPDATE users SET email = NULL, password_hash = NULL, nickname = '탈퇴 회원', deleted_at = UTC_TIMESTAMP(6)
            WHERE user_id = #{id}
            """)
    void deleteAccount(String id);

    @Delete("""
            DELETE m FROM plan_messages m
            JOIN plan_requests r ON r.request_id = m.request_id
            JOIN planner_sessions s ON s.session_id = r.session_id
            WHERE s.user_id = #{userId}
            """)
    void deleteChatHistory(String userId);

    @Insert("""
            INSERT INTO planner_sessions (session_id, user_id, refresh_hash, expires_at)
            VALUES (#{sessionId}, #{userId}, #{hash}, #{expiresAt})
            """)
    void insertSession(@Param("sessionId") String sessionId, @Param("userId") String userId,
                       @Param("hash") String hash, @Param("expiresAt") LocalDateTime expiresAt);

    @Select("""
            SELECT s.session_id, s.user_id FROM planner_sessions s
            JOIN users u ON u.user_id = s.user_id
            WHERE s.refresh_hash = #{hash} AND s.revoked_at IS NULL
              AND s.expires_at > UTC_TIMESTAMP(6) AND u.deleted_at IS NULL
            """)
    LoginSession findRefreshSession(String hash);

    @Update("""
            UPDATE planner_sessions SET refresh_hash = #{newHash}
            WHERE session_id = #{id} AND refresh_hash = #{oldHash} AND revoked_at IS NULL
              AND expires_at > UTC_TIMESTAMP(6)
            """)
    int rotateRefresh(@Param("id") String id, @Param("oldHash") String oldHash, @Param("newHash") String newHash);

    @Update("""
            UPDATE planner_sessions SET revoked_at = UTC_TIMESTAMP(6), refresh_hash = NULL
            WHERE refresh_hash = #{hash} AND revoked_at IS NULL
            """)
    void revokeRefresh(String hash);

    @Update("""
            UPDATE planner_sessions SET revoked_at = UTC_TIMESTAMP(6), refresh_hash = NULL
            WHERE user_id = #{userId} AND revoked_at IS NULL
            """)
    void revokeAll(String userId);

    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM planner_sessions s JOIN users u ON u.user_id = s.user_id
                WHERE s.session_id = #{id} AND s.user_id = #{userId} AND s.revoked_at IS NULL
                  AND s.expires_at > UTC_TIMESTAMP(6) AND u.deleted_at IS NULL
            )
            """)
    boolean active(@Param("id") String id, @Param("userId") String userId);
}
