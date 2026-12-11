package com.bbatdaeri.backend.auth.model;

public record Account(String userId, String email, String passwordHash, String nickname) {
}
