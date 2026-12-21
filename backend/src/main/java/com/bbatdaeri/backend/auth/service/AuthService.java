package com.bbatdaeri.backend.auth.service;

import com.bbatdaeri.backend.auth.dto.AuthDtos.*;
import com.bbatdaeri.backend.auth.mapper.AuthMapper;
import com.bbatdaeri.backend.auth.model.Account;
import com.bbatdaeri.backend.auth.model.LoginSession;
import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.commute.CommuteMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AuthService {
    public static final int REFRESH_DAYS = 14;
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    private static final Pattern REFRESH = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final String dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    private final SecureRandom random = new SecureRandom();
    private final AuthMapper mapper;
    private final JwtService jwt;
    private final CommuteMapper commutes;

    public AuthService(AuthMapper mapper, JwtService jwt, CommuteMapper commutes) {
        this.mapper = mapper;
        this.jwt = jwt;
        this.commutes = commutes;
    }

    @Transactional
    public User signup(Signup input) {
        String email = validateEmail(input.email());
        String password = validatePassword(input.password(), 8);
        String nickname = validateNickname(input.nickname());
        String userId = UUID.randomUUID().toString();
        try {
            mapper.insertUser(userId, email, passwords.encode(password), nickname);
        } catch (DuplicateKeyException error) {
            throw ApiException.conflict("EMAIL_EXISTS", "이미 가입된 이메일입니다.");
        }
        return new User(userId, nickname);
    }

    @Transactional
    public LoginResult login(Login input) {
        String email = validateEmail(input.email());
        String password = validatePassword(input.password(), 1);
        Account account = mapper.findByEmail(email);
        boolean matches = passwords.matches(password, account == null ? dummyPasswordHash : account.passwordHash());
        if (!matches || account == null) {
            throw ApiException.unauthorized("이메일 또는 비밀번호를 확인해 주세요.");
        }
        Account active = mapper.lockAccount(account.userId());
        if (active == null) {
            throw ApiException.unauthorized("이메일 또는 비밀번호를 확인해 주세요.");
        }
        String sessionId = UUID.randomUUID().toString();
        String refresh = randomRefresh();
        mapper.insertSession(sessionId, active.userId(), hash(refresh),
                LocalDateTime.now(ZoneOffset.UTC).plusDays(REFRESH_DAYS));
        return new LoginResult(new LoginResponse(jwt.issue(active.userId(), sessionId), "Bearer",
                JwtService.ACCESS_SECONDS, toUser(active)), refresh);
    }

    @Transactional
    public RefreshResult refresh(String token) {
        if (token == null || !REFRESH.matcher(token).matches()) {
            throw ApiException.unauthorized("유효한 리프레시 쿠키가 필요합니다.");
        }
        String oldHash = hash(token);
        LoginSession session = mapper.findRefreshSession(oldHash);
        if (session == null || mapper.lockAccount(session.userId()) == null) {
            throw ApiException.unauthorized("유효한 리프레시 쿠키가 필요합니다.");
        }
        String next = randomRefresh();
        if (mapper.rotateRefresh(session.sessionId(), oldHash, hash(next)) != 1) {
            throw ApiException.unauthorized("유효한 리프레시 쿠키가 필요합니다.");
        }
        return new RefreshResult(new RefreshResponse(jwt.issue(session.userId(), session.sessionId()),
                "Bearer", JwtService.ACCESS_SECONDS), next);
    }

    @Transactional
    public void logout(String token) {
        if (token != null && REFRESH.matcher(token).matches()) {
            mapper.revokeRefresh(hash(token));
        }
    }

    public User me(String userId) {
        Account account = mapper.findAccount(userId);
        if (account == null) {
            throw ApiException.unauthorized("로그인이 필요합니다.");
        }
        return toUser(account);
    }

    @Transactional
    public User update(String userId, ProfileUpdate input) {
        String nickname = validateNickname(input.nickname());
        if (mapper.updateNickname(userId, nickname) != 1) {
            throw ApiException.unauthorized("로그인이 필요합니다.");
        }
        return new User(userId, nickname);
    }

    @Transactional
    public void withdraw(String userId) {
        if (mapper.lockAccount(userId) == null) {
            throw ApiException.unauthorized("로그인이 필요합니다.");
        }
        commutes.deletePlace(userId);
        commutes.delete(userId);
        mapper.deleteChatHistory(userId);
        mapper.deleteAccount(userId);
        mapper.revokeAll(userId);
    }

    private String randomRefresh() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private String validateEmail(String value) {
        if (value == null || value.strip().length() > 254 || !EMAIL.matcher(value.strip()).matches()) {
            throw ApiException.invalid("유효한 이메일 주소를 입력해 주세요.");
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private String validatePassword(String value, int minimumLength) {
        if (value == null || value.length() < minimumLength || value.getBytes(StandardCharsets.UTF_8).length > 72
                || value.indexOf(0) >= 0) {
            throw ApiException.invalid("비밀번호 길이를 확인해 주세요. 가입 시 8자 이상, 최대 72바이트입니다.");
        }
        return value;
    }

    private String validateNickname(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 50) {
            throw ApiException.invalid("닉네임을 1~50자로 입력해 주세요.");
        }
        return value.strip();
    }

    private User toUser(Account account) {
        return new User(account.userId(), account.nickname());
    }

    public record LoginResult(LoginResponse response, String refreshToken) {}
    public record RefreshResult(RefreshResponse response, String refreshToken) {}
}
