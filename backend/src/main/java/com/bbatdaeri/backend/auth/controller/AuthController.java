package com.bbatdaeri.backend.auth.controller;

import com.bbatdaeri.backend.auth.dto.AuthDtos.*;
import com.bbatdaeri.backend.auth.service.AuthService;
import com.bbatdaeri.backend.error.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;


@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "인증")
public class AuthController {
    private final AuthService auth;
    private final RefreshCookie cookies;
    private final Set<String> allowedOrigins;

    public AuthController(AuthService auth, RefreshCookie cookies,
                          @Value("${bbatdaeri.allowed-origins:}") String allowedOrigins) {
        this.auth = auth;
        this.cookies = cookies;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .map(s -> s.endsWith("/") ? s.substring(0, s.length() - 1) : s)
                .filter(s -> !s.isEmpty())
                .map(String::toLowerCase)
                .collect(Collectors.toUnmodifiableSet());
    }

    @PostMapping("/signup")
    @Operation(summary = "이메일 회원가입")
    @ApiResponse(responseCode = "201", description = "회원가입 완료", useReturnTypeSchema = true)
    public ResponseEntity<User> signup(@RequestBody Signup input) {
        return ResponseEntity.status(201).body(auth.signup(input));
    }

    @PostMapping("/login")
    @Operation(summary = "로그인하고 JWT와 리프레시 쿠키 받기")
    public ResponseEntity<LoginResponse> login(@RequestBody Login input, HttpServletRequest request) {
        checkOrigin(request);
        var result = auth.login(input);
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookies.create(result.refreshToken()))
                .body(result.response());
    }

    @PostMapping("/refresh")
    @Operation(summary = "브라우저 리프레시 쿠키로 JWT 재발급")
    public ResponseEntity<RefreshResponse> refresh(@CookieValue(name = RefreshCookie.NAME, required = false) String token,
                                                     HttpServletRequest request) {
        checkOrigin(request);
        var result = auth.refresh(token);
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookies.create(result.refreshToken()))
                .body(result.response());
    }

    @PostMapping("/logout")
    @Operation(summary = "브라우저 리프레시 쿠키로 현재 세션 종료")
    @ApiResponse(responseCode = "204", description = "세션 종료")
    public ResponseEntity<Void> logout(@CookieValue(name = RefreshCookie.NAME, required = false) String token,
                                        HttpServletRequest request) {
        checkOrigin(request);
        auth.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear()).build();
    }

    private void checkOrigin(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        if (origin == null) {
            return;
        }
        String normalizedOrigin = origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin;
        if (allowedOrigins.contains(normalizedOrigin.toLowerCase())) {
            return;
        }
        String requestUrl = request.getRequestURL().toString();
        String expected = requestUrl.substring(0, requestUrl.length() - request.getRequestURI().length());
        if (!expected.equalsIgnoreCase(normalizedOrigin)) {
            throw ApiException.invalid("현재 사이트에서만 인증 요청을 보낼 수 있습니다.");
        }
    }
}
