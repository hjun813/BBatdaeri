package com.bbatdaeri.backend.auth.controller;

import com.bbatdaeri.backend.auth.dto.AuthDtos.*;
import com.bbatdaeri.backend.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "내 계정")
@SecurityRequirement(name = "bearerAuth")
public class UserController {
    private final AuthService auth;
    private final RefreshCookie cookies;

    public UserController(AuthService auth, RefreshCookie cookies) {
        this.auth = auth;
        this.cookies = cookies;
    }

    @GetMapping
    @Operation(summary = "내 계정 조회")
    public User me(Principal user) { return auth.me(user.getName()); }

    @PatchMapping
    @Operation(summary = "닉네임 변경")
    public User update(Principal user, @RequestBody ProfileUpdate input) {
        return auth.update(user.getName(), input);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "내 계정 탈퇴 및 전체 세션 종료")
    public ResponseEntity<Void> withdraw(Principal user) {
        auth.withdraw(user.getName());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear()).build();
    }
}
