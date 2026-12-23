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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;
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
    @Autowired JdbcTemplate database;

    @Test
    void keepsShortBreakBudgetThroughDetailEditsAndReplacements() throws Exception {
        Session session = signupAndLogin();
        for (double latitude : new double[]{38.046, 38.047, 38.052, 38.053}) {
            String id = UUID.randomUUID().toString();
            database.update("""
                    INSERT INTO places (place_id, source_type, external_id, name, category, latitude, longitude,
                                        expected_stay_min, food_type)
                    VALUES (?, 'TEST', ?, '귀가 근처 테스트 카페', 'FOOD', ?, 127.9, 45, 'CAFE')
                    """, id, id, latitude);
        }
        String route = """
                "origin":{"latitude":37.9,"longitude":127.9},"returnTo":{"latitude":38.05,"longitude":127.9}
                """;
        String input = """
                {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","transport":"TRANSIT",
                 "visitAt":"2027-01-08T18:00:00+09:00","preferredCategories":["CAFE"],"extraBudgetMinutes":30,%s}
                """.formatted(route);
        JsonNode created = read(send(post(PLANS), session, input, "short-budget", 201));
        String path = PLANS + "/" + created.path("requestId").asText();
        JsonNode first = created.path("plan");
        String originalId = first.path("planId").asText();
        assertShortBreak(first, 30, 10);
        assertTrue(first.at("/steps/0/latitude").asDouble() > 38.04);
        assertTrue(first.path("totalMinutes").asInt() > 80);
        assertEquals(originalId, read(send(post(PLANS), session, input, "short-budget", 201)).at("/plan/planId").asText());

        String refresh = input.stripTrailing().replaceFirst("}$", "")
                + ",\"excludePlaceIds\":[\"" + first.at("/steps/0/placeId").asText() + "\"]}";
        JsonNode refreshed = read(send(post(PLANS).param("optionCount", "3"), session, refresh, "short-budget-refresh", 201));
        assertEquals(3, refreshed.path("options").size());
        for (JsonNode option : refreshed.path("options")) {
            assertShortBreak(option, 30, 10);
            assertNotEquals(first.at("/steps/0/placeId"), option.at("/steps/0/placeId"));
        }

        JsonNode edited = read(send(patch(path), session, "{\"fatigueLevel\":\"MEDIUM\"," + route + "}", "keep-budget", 200));
        assertEquals(30, edited.at("/conditions/extraBudgetMinutes").asInt());
        assertShortBreak(edited.path("plan"), 30, 10);
        JsonNode expanded = read(send(patch(path), session, "{\"extraBudgetMinutes\":60," + route + "}", "expand-budget", 200));
        assertShortBreak(expanded.path("plan"), 60, 15);
        JsonNode detail = read(send(get(path), session, "", null, 200));
        assertEquals(60, detail.at("/conditions/extraBudgetMinutes").asInt());
        assertShortBreak(detail.path("latestPlan"), 60, 15);
        assertShortBreak(read(send(get(path + "/versions/" + originalId), session, "", null, 200)), 30, 10);

        String chat = """
                {"basePlanId":"%s","text":"1번 카페를 다른 카페로 바꿔줘",%s}
                """.formatted(originalId, route);
        JsonNode revised = read(send(post(path + "/messages"), session, chat, "chat-keep-budget", 200));
        assertShortBreak(revised.path("plan"), 30, 10);
        assertNotEquals(first.at("/steps/0/placeId"), revised.at("/plan/steps/0/placeId"));

        JsonNode swapped = read(send(post(path + "/steps/1/swap"), session,
                "{\"basePlanId\":\"" + originalId + "\"," + route + "}", "swap-keep-budget", 200));
        assertShortBreak(swapped.path("plan"), 30, 10);
        assertNotEquals(revised.at("/plan/steps/0/placeId"), swapped.at("/plan/steps/0/placeId"));

        JsonNode empty = read(send(patch(path), session, "{\"preferredCategories\":[\"RESTAURANT\"]," + route + "}", "empty-budget", 200));
        assertEquals("NO_MATCH", empty.path("outcome").asText());
        assertEquals(swapped.at("/plan/planId"), read(send(get(path), session, "", null, 200)).at("/latestPlan/planId"));
    }

    @Test
    void exploreChatIncludesSelectedRestaurantWithoutAddingAnAdjacentRestaurant() throws Exception {
        Session session = signupAndLogin();
        String selected = UUID.randomUUID().toString();
        String otherRestaurant = UUID.randomUUID().toString();
        String cafe = UUID.randomUUID().toString();
        database.update("""
                INSERT INTO places (place_id, source_type, external_id, name, category, area_code, latitude, longitude,
                                    expected_stay_min, food_type)
                VALUES (?, 'TEST', ?, '선택한 식당', 'FOOD', 'KR_30200', 36.3550, 127.2980, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '가까운 식당', 'FOOD', 'KR_30200', 36.3551, 127.2981, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '가까운 카페', 'FOOD', 'KR_30200', 36.3560, 127.2990, 45, 'CAFE')
                """, selected, selected, otherRestaurant, otherRestaurant, cafe, cafe);
        mvc.perform(get("/api/v1/places/region").param("lat", "36.3550").param("lng", "127.2980"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.areaPrefix").value("KR_30"));
        mvc.perform(get("/api/v1/places").param("areaPrefix", "KR_30").param("category", "FOOD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.placeId == '%s')]".formatted(selected)).isNotEmpty());
        JsonNode started = read(send(post(PLANS), session, "{\"contextType\":\"WEEKEND\"}", "explore-chat", 201));
        String path = PLANS + "/" + started.path("requestId").asText();
        String message = """
                {"text":"2027-01-09 오후 2시에 선택한 식당 포함해서 2곳 코스 짜줘", "includePlaceId":"%s"}
                """.formatted(selected);
        JsonNode reply = read(send(post(path + "/messages"), session, message, "explore-selected", 200));
        assertEquals("PLAN_READY", reply.path("outcome").asText());
        JsonNode steps = reply.at("/plan/steps");
        assertEquals(2, steps.size());
        assertEquals(Set.of(selected, cafe), Set.of(steps.get(0).path("placeId").asText(), steps.get(1).path("placeId").asText()));
        JsonNode stored = read(send(get(path), session, "", null, 200));
        assertEquals("KR_30200", stored.at("/conditions/areaCode").asText());
        assertEquals(reply.at("/plan/planId"), stored.at("/latestPlan/planId"));
    }

    private void assertShortBreak(JsonNode plan, int budget, int maxDetour) {
        assertEquals(budget, plan.path("extraBudgetMinutes").asInt());
        assertEquals(1, plan.path("steps").size());
        JsonNode step = plan.at("/steps/0");
        int stay = step.path("plannedStayMinutes").asInt();
        int detour = plan.path("extraTravelMinutes").asInt();
        assertTrue(stay >= 20 && stay % 5 == 0 && stay + detour <= budget);
        assertTrue(detour >= 0 && detour <= maxDetour);
        assertEquals(OffsetDateTime.parse(step.path("leaveAt").asText()).plusMinutes(plan.path("returnTravelMinutes").asInt()),
                OffsetDateTime.parse(plan.path("estimatedHomeAt").asText()));
    }

    @Test
    void offersThreePersistedOptionsAndConfirmsTheUsersChoice() throws Exception {
        Session owner = signupAndLogin();
        JsonNode result = read(send(post(PLANS).param("optionCount", "3"), owner, CREATE, "options", 201));
        JsonNode options = result.path("options");
        assertEquals(3, options.size());
        assertEquals(result.path("plan"), options.get(0));
        assertEquals(result, read(send(post(PLANS).param("optionCount", "3"), owner, CREATE, "options", 201)));
        send(post(PLANS).param("optionCount", "2"), owner, CREATE, "options", 409);

        String path = PLANS + "/" + result.path("requestId").asText();
        String selected = options.get(1).path("planId").asText();
        mvc.perform(get(PLANS).param("state", "DRAFT").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        // V13 populated the plan pointer for older recommendations without a registration action.
        database.update("UPDATE plan_requests SET draft_plan_id = ? WHERE request_id = ?",
                options.get(0).path("planId").asText(), result.path("requestId").asText());
        mvc.perform(get(PLANS).param("state", "DRAFT").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(path).header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.savedDraft").isEmpty());
        String draft = "{\"planId\":\"" + selected + "\"}";
        send(put(path + "/draft"), signupAndLogin(), draft, null, 404);
        send(put(path + "/draft"), owner, "{\"planId\":\"foreign-plan\"}", null, 404);
        send(put(path + "/draft"), owner, draft, null, 204);
        send(put(path + "/draft"), owner, draft, null, 204);
        mvc.perform(get(PLANS).param("state", "DRAFT").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].draftRegistered").value(true))
                .andExpect(jsonPath("$.items[0].planId").value(selected));
        mvc.perform(get(path).header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.savedDraft.plan.planId").value(selected))
                .andExpect(jsonPath("$.savedDraft.conditions.visitAt").exists());
        JsonNode confirmation = read(send(put(path + "/confirmation"), owner,
                "{\"planId\":\"" + selected + "\",\"expectedPlanId\":null}", null, 200));
        assertEquals(selected, confirmation.at("/confirmation/planId").asText());
        send(put(path + "/draft"), owner, draft, null, 409);
        mvc.perform(get(path).header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedPlan.planId").value(selected));
    }

    @Test
    void revertsAndDeletesConfirmedOrCompletedSchedules() throws Exception {
        Session owner = signupAndLogin();
        Session outsider = signupAndLogin();
        JsonNode created = read(send(post(PLANS), owner, CREATE, "cancel", 201));
        String requestId = created.path("requestId").asText();
        String path = PLANS + "/" + requestId;
        String planId = created.at("/plan/planId").asText();
        String confirm = "{\"planId\":\"" + planId + "\",\"expectedPlanId\":null}";
        send(put(path + "/confirmation"), owner, confirm, null, 200);
        send(delete(path + "/confirmation").param("expectedPlanId", planId), outsider, "", null, 404);
        send(delete(path + "/confirmation").param("expectedPlanId", "older-version"), owner, "", null, 409);
        send(delete(path + "/confirmation").param("expectedPlanId", planId), owner, "", null, 204);
        send(delete(path + "/confirmation").param("expectedPlanId", planId), owner, "", null, 204);
        mvc.perform(get(path).header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("DRAFT"))
                .andExpect(jsonPath("$.latestPlan.planId").value(planId))
                .andExpect(jsonPath("$.savedDraft.plan.planId").value(planId))
                .andExpect(jsonPath("$.confirmation").isEmpty());
        send(put(path + "/confirmation"), owner, confirm, null, 200);
        send(delete(path), owner, "", null, 409);
        send(delete(path).param("expectedState", "CONFIRMED"), outsider, "", null, 404);
        send(delete(path).param("expectedState", "CONFIRMED"), owner, "", null, 204);
        send(get(path), owner, "", null, 404);

        JsonNode another = read(send(post(PLANS), owner, CREATE, "complete", 201));
        String completedPath = PLANS + "/" + another.path("requestId").asText();
        String completedPlanId = another.at("/plan/planId").asText();
        String version = "{\"planId\":\"" + completedPlanId + "\"}";
        send(put(completedPath + "/confirmation"), owner, version, null, 200);
        JsonNode completed = read(send(put(completedPath + "/completion"), owner, version, null, 200));
        String completedAt = completed.at("/confirmation/completedAt").asText();
        String month = completedAt.substring(0, 7);
        send(put(completedPath + "/feedback"), owner, "{\"satisfaction\":5}", null, 200);
        String completionPath = completedPath + "/completion";
        send(delete(completionPath).param("expectedCompletedAt", completedAt), outsider, "", null, 404);
        String staleCompletion = OffsetDateTime.parse(completedAt).minusSeconds(1).toString();
        send(delete(completionPath).param("expectedCompletedAt", staleCompletion), owner, "", null, 409);
        send(delete(completionPath).param("expectedCompletedAt", completedAt), owner, "", null, 204);
        send(delete(completionPath).param("expectedCompletedAt", completedAt), owner, "", null, 204);
        mvc.perform(get(completedPath).header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CONFIRMED"))
                .andExpect(jsonPath("$.confirmation.planId").value(completedPlanId))
                .andExpect(jsonPath("$.confirmation.completedAt").isEmpty())
                .andExpect(jsonPath("$.feedback").isEmpty());
        mvc.perform(get("/api/v1/calendar").param("month", month).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        send(put(completionPath), owner, version, null, 200);
        mvc.perform(get(completedPath + "/feedback").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.satisfaction").value(5));
        send(delete(completedPath + "/confirmation").param("expectedPlanId", completedPlanId), owner, "", null, 409);
        send(delete(completedPath).param("expectedState", "CONFIRMED"), owner, "", null, 409);
        send(delete(completedPath).param("expectedState", "COMPLETED"), owner, "", null, 204);
        send(get(completedPath), owner, "", null, 404);
        send(get(completedPath + "/feedback"), owner, "", null, 404);
        mvc.perform(get("/api/v1/calendar").param("month", month).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(PLANS).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void recommendsDinnerBeforeSightseeingAndSpreadsPlacesAcrossOptions() throws Exception {
        String prefix = "diverse-" + UUID.randomUUID();
        for (int index = 0; index < 3; index++) {
            database.update("""
                    INSERT INTO places (place_id, source_type, external_id, name, category, latitude, longitude,
                                        expected_stay_min, food_type)
                    VALUES (?, 'TEST', ?, '검증 식당', 'FOOD', 33.450, ?, 45, 'RESTAURANT'),
                           (?, 'TEST', ?, '검증 볼거리', 'CULTURE', 33.452, ?, 40, NULL)
                    """, prefix + "-meal-" + index, prefix + "-meal-" + index, 126.57 + index * 0.001,
                    prefix + "-sight-" + index, prefix + "-sight-" + index, 126.57 + index * 0.001);
        }
        Session owner = signupAndLogin();
        String input = """
                {"contextType":"AFTER_WORK","fatigueLevel":"LOW","availableMinutes":240,
                 "origin":{"latitude":33.450,"longitude":126.570},"returnTo":{"latitude":33.450,"longitude":126.570},
                 "visitAt":"2027-01-08T17:30:00+09:00"}
                """;
        JsonNode options = read(send(post(PLANS).param("optionCount", "3"), owner, input, "diversity", 201)).path("options");
        assertEquals(3, options.size());
        var shown = new HashSet<String>();
        for (JsonNode option : options) {
            JsonNode steps = option.path("steps");
            assertEquals(2, steps.size());
            assertEquals("FOOD", steps.get(0).path("category").asText());
            assertEquals("CULTURE", steps.get(1).path("category").asText());
            for (JsonNode step : steps) {
                assertTrue(shown.add(step.path("placeId").asText()));
            }
        }

        String shortInput = input.replace("\"availableMinutes\":240", "\"availableMinutes\":60");
        var shortOptions = read(send(post(PLANS).param("optionCount", "3"), owner, shortInput, "short-options", 201))
                .path("options");
        assertEquals(3, shortOptions.size());
        for (JsonNode option : shortOptions) {
            assertEquals(1, option.path("steps").size());
        }
    }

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
        send(put(path + "/draft"), owner, "{\"planId\":\"" + plan + "\"}", null, 204);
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
    void weekendDefaultsTheVisitTimeAndRefreshRotatesCookie() throws Exception {
        Session session = signupAndLogin();
        JsonNode start = read(send(post(PLANS), session, "{\"contextType\":\"WEEKEND\"}", "weekend", 201));
        String path = PLANS + "/" + start.path("requestId").asText();
        assertEquals("AWAITING_MESSAGE", start.path("outcome").asText());
        var result = read(send(post(path + "/messages"), session, "{\"text\":\"성수에서 전시랑 카페\"}", "ask", 200));
        assertEquals("PLAN_READY", result.path("outcome").asText());
        assertTrue(result.path("missingFields").isEmpty());
        assertEquals(2, result.at("/plan/steps").size());
        var stored = read(send(get(path), session, "", null, 200));
        var visitAt = OffsetDateTime.parse(stored.at("/conditions/visitAt").asText());
        assertEquals(java.time.DayOfWeek.SATURDAY, visitAt.getDayOfWeek());
        assertEquals(14, visitAt.getHour());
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

    @Test
    void chatPairsARestaurantWithACafeAndKeepsTheRequestedTypesWhenNoneFit() throws Exception {
        String prefix = "cafe-" + UUID.randomUUID();
        String restaurant = prefix + "-meal";
        String otherRestaurant = prefix + "-other";
        String cafe = prefix + "-cafe";
        database.update("""
                INSERT INTO places (place_id, source_type, external_id, name, category, area_code, latitude, longitude,
                                    expected_stay_min, food_type)
                VALUES (?, 'TEST', ?, '첫 식당', 'FOOD', 'KR_99999', 35.1790, 129.0700, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '두 번째 식당', 'FOOD', 'KR_99999', 35.1790, 129.0695, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '디저트 카페', 'FOOD', 'KR_99999', 35.1790, 129.0720, 40, 'CAFE')
                """, restaurant, restaurant, otherRestaurant, otherRestaurant, cafe, cafe);

        Session owner = signupAndLogin();
        String origin = "\"origin\":{\"latitude\":35.1790,\"longitude\":129.0700}";
        var initial = read(send(post(PLANS), owner, """
                {"contextType":"AFTER_WORK","fatigueLevel":"MEDIUM","preferredCategories":["RESTAURANT"],
                 "maxStops":1,"visitAt":"2027-01-08T14:00:00+09:00","availableMinutes":90,%s}
                """.formatted(origin), "initial-meal", 201));
        assertEquals("PLAN_READY", initial.path("outcome").asText());
        String path = PLANS + "/" + initial.path("requestId").asText();
        String message = """
                {"text":"음식점 - 카페 코스로 2시간 일정짜줘","basePlanId":"%s",%s}
                """.formatted(initial.at("/plan/planId").asText(), origin);
        var response = read(send(post(path + "/messages"), owner, message, "meal-with-cafe", 200));
        assertEquals("PLAN_READY", response.path("outcome").asText());
        assertEquals(2, response.at("/plan/steps").size());
        assertEquals(restaurant, response.at("/plan/steps/0/placeId").asText());
        assertEquals(cafe, response.at("/plan/steps/1/placeId").asText());
        assertEquals("CAFE", response.at("/plan/steps/1/category").asText());

        String planId = response.at("/plan/planId").asText();
        mvc.perform(get(path + "/versions/" + planId).header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.steps[1].category").value("CAFE"));

        var weekend = read(send(post(PLANS), owner, "{\"contextType\":\"WEEKEND\"}", "weekend-cafe", 201));
        String weekendPath = PLANS + "/" + weekend.path("requestId").asText() + "/messages";
        var weekendReply = read(send(post(weekendPath), owner, """
                {"text":"KR_99999 2027-01-09 오후 2시에 음식점 - 카페 코스로 2시간 일정짜줘"}
                """, "weekend-meal-with-cafe", 200));
        assertEquals("PLAN_READY", weekendReply.path("outcome").asText());
        assertEquals(restaurant, weekendReply.at("/plan/steps/0/placeId").asText());
        assertEquals(cafe, weekendReply.at("/plan/steps/1/placeId").asText());

        var dessertReply = read(send(post(weekendPath), owner, "{\"text\":\"4시간 있는데 조용한 카페 하나만 추천해줘\"}",
                "weekend-dessert", 200));
        assertEquals("PLAN_READY", dessertReply.path("outcome").asText());
        assertEquals(1, dessertReply.at("/plan/steps").size());
        assertEquals(cafe, dessertReply.at("/plan/steps/0/placeId").asText());

        database.update("UPDATE places SET is_active = FALSE WHERE place_id = ?", cafe);
        var noMatch = read(send(post(path + "/messages"), owner, message, "meal-without-cafe", 200));
        assertEquals("NO_MATCH", noMatch.path("outcome").asText());
    }

    @Test
    void changesOnlyTheRestaurantAndKeepsChatAndCompletedCalendarHistory() throws Exception {
        String prefix = "history-" + UUID.randomUUID();
        database.update("""
                INSERT INTO places (place_id, source_type, external_id, name, category, latitude, longitude, expected_stay_min, food_type)
                VALUES (?, 'TEST', ?, '첫 식당', 'FOOD', 35.15990, 129.16080, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '다른 식당', 'FOOD', 35.16100, 129.16080, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '세 번째 식당', 'FOOD', 35.16140, 129.16100, 45, 'RESTAURANT'),
                       (?, 'TEST', ?, '전시 장소', 'CULTURE', 35.16050, 129.16200, 60, NULL)
                """, prefix + "-a", prefix + "-a", prefix + "-b", prefix + "-b",
                prefix + "-d", prefix + "-d", prefix + "-c", prefix + "-c");

        Session owner = signupAndLogin();
        Session other = signupAndLogin();
        String route = """
                "origin":{"latitude":35.1599,"longitude":129.1604},
                "returnTo":{"latitude":35.1622,"longitude":129.1631}
                """;
        JsonNode initial = read(send(post(PLANS), owner, """
                {"contextType":"AFTER_WORK","fatigueLevel":"MEDIUM","availableMinutes":180,
                 "preferredCategories":["RESTAURANT","CULTURE"],"maxStops":2,"visitAt":"2027-01-08T17:30:00+09:00",%s}
                """.formatted(route), "two-stops", 201));
        assertEquals("PLAN_READY", initial.path("outcome").asText());
        String requestId = initial.path("requestId").asText();
        String path = PLANS + "/" + requestId;
        String originalId = initial.at("/plan/planId").asText();
        JsonNode original = initial.at("/plan/steps");
        assertEquals(2, original.size());
        int meal = original.get(0).path("category").asText().equals("FOOD") ? 0 : 1;
        int fixed = 1 - meal;
        assertEquals("FOOD", original.get(meal).path("category").asText());
        assertEquals("CULTURE", original.get(fixed).path("category").asText());

        send(put(path + "/confirmation"), owner, "{\"planId\":\"" + originalId + "\"}", null, 200);
        String message = """
                {"text":"식당만 바꿔줘","basePlanId":"%s",%s}
                """.formatted(originalId, route);
        JsonNode reply = read(send(post(path + "/messages"), owner, message, "replace-restaurant", 200));
        assertEquals("PLAN_READY", reply.path("outcome").asText());
        assertEquals(reply, read(send(post(path + "/messages"), owner, message, "replace-restaurant", 200)));
        assertEquals(originalId, reply.at("/plan/parentPlanId").asText());
        String revisedId = reply.at("/plan/planId").asText();
        assertOnlySwapped(original, reply.at("/plan/steps"), meal, fixed);

        JsonNode direct = read(send(post(path + "/steps/" + (meal + 1) + "/swap"), owner,
                """
                {"basePlanId":"%s",%s}
                """.formatted(originalId, route), "direct-swap", 200));
        assertEquals("PLAN_READY", direct.path("outcome").asText());
        assertOnlySwapped(original, direct.at("/plan/steps"), meal, fixed);
        assertNotEquals(reply.at("/plan/steps").get(meal).path("placeId"),
                direct.at("/plan/steps").get(meal).path("placeId"));
        var exhausted = read(send(post(path + "/steps/" + (meal + 1) + "/swap"), owner, """
                {"basePlanId":"%s",%s}
                """.formatted(direct.at("/plan/planId").asText(), route), "swap-exhausted", 200));
        assertEquals("NO_MATCH", exhausted.path("outcome").asText());

        mvc.perform(get(path + "/versions/" + originalId).header("Authorization", bearer(other))).andExpect(status().isNotFound());
        mvc.perform(get(path + "/messages").header("Authorization", bearer(other))).andExpect(status().isNotFound());
        assertEquals(original, read(mvc.perform(get(path + "/versions/" + originalId).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn()).path("steps"));
        var page = read(mvc.perform(get(path + "/versions").param("limit", "1").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(direct.at("/plan/planId").asText(), page.path("nextCursor").asText());
        mvc.perform(get(path + "/versions").param("cursor", page.path("nextCursor").asText()).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
        var messages = read(mvc.perform(get(path + "/messages").param("limit", "1").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn());
        assertEquals("USER", messages.at("/items/0/role").asText());
        mvc.perform(get(path + "/messages").param("cursor", messages.path("nextCursor").asText()).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.items[0].planId").value(revisedId));
        mvc.perform(get("/api/v1/chats").header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].requestId").value(requestId));

        mvc.perform(get(path).header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmation.planId").value(originalId));
        send(put(path + "/confirmation"), owner,
                "{\"planId\":\"" + revisedId + "\",\"expectedPlanId\":\"" + originalId + "\"}", null, 200);
        JsonNode complete = read(send(put(path + "/completion"), owner, "{\"planId\":\"" + revisedId + "\"}", null, 200));
        assertEquals("COMPLETED", complete.path("state").asText());
        String month = complete.at("/confirmation/completedAt").asText().substring(0, 7);
        mvc.perform(get("/api/v1/calendar").param("month", month).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].feedback").isEmpty());
        send(put(path + "/feedback"), owner, "{\"satisfaction\":5,\"comment\":\"좋아요\"}", null, 200);
        mvc.perform(get("/api/v1/calendar").param("month", month).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].planId").value(revisedId))
                .andExpect(jsonPath("$.items[0].feedback.satisfaction").value(5));
        mvc.perform(get("/api/v1/calendar").param("month", month).header("Authorization", bearer(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    private void assertOnlySwapped(JsonNode original, JsonNode revised, int meal, int fixed) {
        assertEquals(2, revised.size());
        assertNotEquals(original.get(meal).path("placeId").asText(), revised.get(meal).path("placeId").asText());
        assertEquals(original.get(fixed).path("placeId").asText(), revised.get(fixed).path("placeId").asText());
        assertEquals(original.get(fixed).path("stepNo").asInt(), revised.get(fixed).path("stepNo").asInt());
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
