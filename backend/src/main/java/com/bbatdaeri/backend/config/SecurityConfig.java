package com.bbatdaeri.backend.config;

import com.bbatdaeri.backend.auth.service.JwtService;
import com.bbatdaeri.backend.error.ApiError;
import com.bbatdaeri.backend.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

import static jakarta.servlet.http.HttpServletResponse.*;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {
    private static final String[] PUBLIC_AUTH = {
        "/api/v1/auth/signup", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout"
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json,
                                            ObjectProvider<JwtService> jwt) throws Exception {
        return http
                // Cookie endpoints enforce same-origin and SameSite; personal endpoints require a bearer header.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(requests -> requests.requestMatchers(PUBLIC_AUTH).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/places", "/api/v1/places/region", "/api/v1/movie-guide").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/routes/path").permitAll()
                        .requestMatchers("/actuator/health", "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")
                        .permitAll().anyRequest().authenticated())
                .addFilterBefore(new AccessTokenFilter(jwt, json), AnonymousAuthenticationFilter.class)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ignored) ->
                                writeError(request, response, json, SC_UNAUTHORIZED, "AUTH_REQUIRED", "로그인이 필요합니다."))
                        .accessDeniedHandler((request, response, ignored) ->
                                writeError(request, response, json, SC_FORBIDDEN, "ACCESS_DENIED", "요청에 접근할 수 없습니다.")))
                .build();
    }

    private static void writeError(HttpServletRequest request, HttpServletResponse response, ObjectMapper json,
                                   int status, String code, String message) throws IOException {
        response.setStatus(status);
        if (status == SC_UNAUTHORIZED) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), ApiError.of(request, code, message));
    }

    private static class AccessTokenFilter extends OncePerRequestFilter {
        private final ObjectProvider<JwtService> jwt;
        private final ObjectMapper json;

        private AccessTokenFilter(ObjectProvider<JwtService> jwt, ObjectMapper json) {
            this.jwt = jwt;
            this.json = json;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            return List.of(PUBLIC_AUTH).contains(request.getServletPath());
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String authorization = request.getHeader("Authorization");
            if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
                try {
                    var principal = jwt.getObject().authenticate(authorization.substring(7));
                    var context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
                    SecurityContextHolder.setContext(context);
                } catch (ApiException error) {
                    writeError(request, response, json, error.status().value(), error.code(), error.getMessage());
                    return;
                } catch (DataAccessResourceFailureException error) {
                    writeError(request, response, json, SC_SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
                            "데이터 연결이 일시적으로 불가능합니다.");
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }
}
