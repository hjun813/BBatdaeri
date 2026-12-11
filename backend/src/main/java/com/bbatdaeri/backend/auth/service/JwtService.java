package com.bbatdaeri.backend.auth.service;

import com.bbatdaeri.backend.auth.mapper.AuthMapper;
import com.bbatdaeri.backend.error.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

@Service
public class JwtService {
    public static final long ACCESS_SECONDS = 900;
    private static final String ISSUER = "bbatdaeri";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final String HEADER = encode("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
    private final AuthMapper mapper;
    private final ObjectMapper json;
    private volatile byte[] secret;

    public JwtService(AuthMapper mapper, ObjectMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    public String issue(String userId, String sessionId) {
        long now = Instant.now().getEpochSecond();
        try {
            String claims = encode(json.writeValueAsString(Map.of("iss", ISSUER, "sub", userId,
                    "sid", sessionId, "iat", now, "exp", now + ACCESS_SECONDS, "jti", java.util.UUID.randomUUID().toString())));
            String unsigned = HEADER + "." + claims;
            return unsigned + "." + ENCODER.encodeToString(sign(unsigned));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not encode access token", error);
        }
    }

    public Session authenticate(String token) {
        if (token.length() > 2048) {
            throw invalidToken();
        }
        String[] fields = token.split("\\.", -1);
        if (fields.length != 3 || !HEADER.equals(fields[0])) {
            throw invalidToken();
        }
        try {
            byte[] actual = DECODER.decode(fields[2]);
            byte[] expected = sign(fields[0] + "." + fields[1]);
            if (!MessageDigest.isEqual(actual, expected)) {
                throw invalidToken();
            }
            JsonNode claims = json.readTree(DECODER.decode(fields[1]));
            String userId = claims.path("sub").asText();
            String sessionId = claims.path("sid").asText();
            if (!ISSUER.equals(claims.path("iss").asText()) || userId.isBlank() || sessionId.isBlank()
                    || claims.path("exp").asLong() <= Instant.now().getEpochSecond()
                    || !mapper.active(sessionId, userId)) {
                throw invalidToken();
            }
            return new Session(userId, sessionId);
        } catch (IOException | IllegalArgumentException error) {
            throw invalidToken();
        }
    }

    public String fingerprint(String value) {
        return HexFormat.of().formatHex(sign("request:" + value));
    }

    private byte[] sign(String value) {
        try {
            byte[] key = secret;
            if (key == null) {
                key = HexFormat.of().parseHex(mapper.signingKey());
                secret = key;
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Could not sign data", error);
        }
    }

    private static String encode(String value) {
        return ENCODER.encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static ApiException invalidToken() {
        return ApiException.unauthorized("유효한 액세스 토큰이 필요합니다.");
    }

    public record Session(String userId, String sessionId) implements java.security.Principal {
        @Override
        public String getName() { return userId; }
    }
}
