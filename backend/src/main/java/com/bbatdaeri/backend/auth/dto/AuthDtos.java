package com.bbatdaeri.backend.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public final class AuthDtos {
    private AuthDtos() {}

    public record Signup(@Schema(example = "swagger@example.com") String email,
                         @Schema(example = "DemoPassword123!") String password,
                         @Schema(example = "빳대리") String nickname) {}
    public record Login(@Schema(example = "swagger@example.com") String email,
                        @Schema(example = "DemoPassword123!") String password) {}
    public record ProfileUpdate(@Schema(example = "새 닉네임") String nickname) {}
    public record User(String userId, String nickname) {}
    public record LoginResponse(String accessToken, String tokenType, long expiresIn, User user) {}
    public record RefreshResponse(String accessToken, String tokenType, long expiresIn) {}
}
