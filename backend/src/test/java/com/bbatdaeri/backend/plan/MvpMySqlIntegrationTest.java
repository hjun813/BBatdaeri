package com.bbatdaeri.backend.plan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "BBATDAERI_MYSQL_TEST", matches = "true")
class MvpMySqlIntegrationTest {
    private static final String AUTH = "/api/v1/auth";
    private static final String ME = "/api/v1/users/me";
    private static final String PLANS = "/api/v1/plan-requests";
    private static final String CREATE = """
            {"contextType":"AFTER_WORK","fatigueLevel":"MEDIUM","availableMinutes":120,
             "origin":{"latitude":37.5441,"longitude":127.0553},
             "returnTo":{"latitude":37.55,"longitude":127.06},"visitAt":"2027-01-08T17:30:00+09:00"}
            """;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void jwtOwnershipAndFullAfterWorkLifecycle() throws Exception {
        Session owner = signupAndLogin();
        Session outsider = signupAndLogin();
        mvc.perform(get(ME).header("Authorization", "Bearer " + owner.token() + "bad"))
                .andExpect(status().isUnauthorized());
        mvc.perform(patch(ME).header("Authorization", bearer(owner)).contentType("application/json")
                        .content("{\"nickname\":\"새 닉네임\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("새 닉네임"));

        JsonNode initial = read(send(post(PLANS), owner, CREATE, "create", 201));
        assertEquals("PLAN_READY", initial.path("outcome").asText());
        assertEquals(initial, read(send(post(PLANS), owner, CREATE, "create", 201)));
        send(post(PLANS), owner, CREATE.replace("MEDIUM", "HIGH"), "create", 409);
        JsonNode high = read(send(post(PLANS), owner, CREATE.replace("MEDIUM", "HIGH"), "create-high", 201));
        assertEquals(1, high.at("/plan/steps").size());
        mvc.perform(delete(PLANS + "/" + high.path("requestId").asText()).header("Authorization", bearer(owner)))
                .andExpect(status().isNoContent());
        String id = initial.path("requestId").asText();
        String path = PLANS + "/" + id;
        String plan = initial.at("/plan/planId").asText();
        mvc.perform(get(path).header("Authorization", bearer(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(PLANS).param("state", "DRAFT").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].requestId").value(id));

        JsonNode patched = read(send(patch(path), owner, CREATE.replace("MEDIUM", "LOW"), "patch", 200));
        assertEquals(plan, patched.at("/plan/parentPlanId").asText());
        String latest = patched.at("/plan/planId").asText();
        send(put(path + "/confirmation"), owner, "{\"planId\":\"" + latest + "\",\"expectedPlanId\":null}", null, 200);

        String chat = """
                {"text":"산책 한 곳으로 바꿔줘","basePlanId":"%s","origin":{"latitude":37.5441,"longitude":127.0553}}
                """.formatted(latest);
        JsonNode revised = read(send(post(path + "/messages"), owner, chat, "revision", 200));
        assertEquals("PLAN_READY", revised.path("outcome").asText());
        assertEquals(latest, revised.at("/plan/parentPlanId").asText());
        assertEquals("OUTDOOR", revised.at("/plan/steps/0/category").asText());
        assertEquals(latest, read(mvc.perform(get(path).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn()).at("/confirmation/planId").asText());
        String replacement = revised.at("/plan/planId").asText();
        send(put(path + "/confirmation"), owner, "{\"planId\":\"" + replacement + "\"}", null, 409);
        send(put(path + "/confirmation"), owner,
                "{\"planId\":\"" + replacement + "\",\"expectedPlanId\":\"" + latest + "\"}", null, 200);

        String feedback = path + "/feedback";
        send(put(feedback), owner, "{\"satisfaction\":5}", null, 409);
        String complete = "{\"planId\":\"" + replacement + "\"}";
        JsonNode completion = read(send(put(path + "/completion"), owner, complete, null, 200));
        assertEquals("COMPLETED", completion.path("state").asText());
        assertEquals(completion, read(send(put(path + "/completion"), owner, complete, null, 200)));
        var first = read(send(put(feedback), owner, "{\"satisfaction\":5,\"comment\":\"좋아요\"}", null, 200));
        assertEquals(first, read(send(put(feedback), owner, "{\"satisfaction\":5,\"comment\":\"좋아요\"}", null, 200)));
        send(put(feedback), owner, "{\"satisfaction\":4}", null, 409);
        var update = read(send(patch(feedback), owner, "{\"satisfaction\":4,\"comment\":null}", null, 200));
        assertEquals(4, update.path("satisfaction").asInt());
        assertTrue(update.path("comment").isNull());
        mvc.perform(get(feedback).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.satisfaction").value(4));
        mvc.perform(delete(feedback).header("Authorization", bearer(owner))).andExpect(status().isNoContent());
        mvc.perform(get(feedback).header("Authorization", bearer(owner))).andExpect(status().isNotFound());
        mvc.perform(delete(ME).header("Authorization", bearer(owner))).andExpect(status().isNoContent());
        mvc.perform(get(path).header("Authorization", bearer(owner))).andExpect(status().isUnauthorized());
    }

    @Test
    void weekendCollectsConditionsAndRefreshRotatesCookie() throws Exception {
        Session session = signupAndLogin();
        JsonNode start = read(send(post(PLANS), session, "{\"contextType\":\"WEEKEND\"}", "weekend", 201));
        String path = PLANS + "/" + start.path("requestId").asText();
        assertEquals("AWAITING_MESSAGE", start.path("outcome").asText());
        var ask = read(send(post(path + "/messages"), session, "{\"text\":\"성수에서 전시랑 카페\"}", "ask", 200));
        assertEquals("visitAt", ask.at("/missingFields/0").asText());
        var result = read(send(post(path + "/messages"), session, "{\"text\":\"2027-01-09 오후 2시\"}", "answer", 200));
        assertEquals("PLAN_READY", result.path("outcome").asText());
        assertEquals(2, result.at("/plan/steps").size());
        send(put(path + "/confirmation"), session, "{\"planId\":\"" + result.at("/plan/planId").asText() + "\"}", null, 409);

        var refreshed = mvc.perform(post(AUTH + "/refresh").cookie(session.cookie())).andExpect(status().isOk()).andReturn();
        Cookie next = refreshed.getResponse().getCookie("bbatdaeri_refresh");
        assertNotNull(next);
        assertNotEquals(session.cookie().getValue(), next.getValue());
        mvc.perform(post(AUTH + "/refresh").cookie(session.cookie())).andExpect(status().isUnauthorized());
        mvc.perform(post(AUTH + "/logout").cookie(next)).andExpect(status().isNoContent());
        mvc.perform(get(ME).header("Authorization", "Bearer " + read(refreshed).path("accessToken").asText()))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/signup'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/plan-requests/{requestId}/messages'].post.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/v1/plan-requests/{requestId}/feedback'].patch").exists());
    }

    private Session signupAndLogin() throws Exception {
        String login = "{\"email\":\"test-" + UUID.randomUUID() + "@example.com\",\"password\":\"IntegrationTest123!\"}";
        send(post(AUTH + "/signup"), null, login.replace("}", ",\"nickname\":\"테스트\"}"), null, 201);
        var response = send(post(AUTH + "/login"), null, login, null, 200);
        Cookie cookie = response.getResponse().getCookie("bbatdaeri_refresh");
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        return new Session(read(response).path("accessToken").asText(), cookie);
    }

    private MvcResult send(MockHttpServletRequestBuilder request, Session session, String payload, String key, int expected)
            throws Exception {
        if (session != null) {
            request.header("Authorization", bearer(session));
        }
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request.contentType("application/json").content(payload))
                .andExpect(status().is(expected)).andReturn();
    }

    private JsonNode read(MvcResult response) throws Exception {
        return json.readTree(response.getResponse().getContentAsByteArray());
    }

    private String bearer(Session session) { return "Bearer " + session.token(); }
    private record Session(String token, Cookie cookie) {}
}
