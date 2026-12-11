package com.bbatdaeri.backend.auth.controller;

import com.bbatdaeri.backend.auth.service.AuthService;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
class RefreshCookie {
    static final String NAME = "bbatdaeri_refresh";
    private final boolean local;

    RefreshCookie(Environment environment) {
        local = environment.acceptsProfiles(Profiles.of("local"));
    }

    String create(String value) {
        return build(value, Duration.ofDays(AuthService.REFRESH_DAYS));
    }

    String clear() {
        return build("", Duration.ZERO);
    }

    private String build(String value, Duration duration) {
        return ResponseCookie.from(NAME, value).httpOnly(true).secure(!local).sameSite("Strict")
                .path("/api/v1/auth").maxAge(duration).build().toString();
    }
}
