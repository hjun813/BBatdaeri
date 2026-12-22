package com.bbatdaeri.backend.plan.service;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.PlanDtos.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ChatAdvisorTest {
    @Test
    void providerSelectsOnlyFromServerValidatedOptions() throws Exception {
        ObjectMapper json = new ObjectMapper();
        AtomicReference<String> message = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> choice = new AtomicReference<>("1");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            message.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = ("{\"choices\":[{\"message\":{\"content\":\"" + choice.get() + "\"}}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();
        try {
            var advisor = new ChatAdvisor("http://127.0.0.1:" + server.getAddress().getPort() + "/chat",
                    "test-model", "test-key", json);
            var step = new Step(1, "demo-park", "예시 공원", "OUTDOOR", 37.55, 127.06, null, null, 4, "산책");
            var first = new Plan("first", null, "첫 번째 코스", 35, null, null, null, null, List.of(step), null);
            var second = new Plan("second", null, "두 번째 코스", 40, null, null, null, null, List.of(step), null);
            var conditions = new Conditions(Fatigue.HIGH, "SEOUL_SEONGDONG", null, Transport.WALK,
                    120, null, List.of("OUTDOOR"), null, 1, null, null);

            assertSame(second, advisor.choose(List.of(first, second), conditions));
            assertEquals("Bearer test-key", authorization.get());
            var outbound = json.readTree(message.get());
            assertEquals("test-model", outbound.path("model").asText());
            var userMessage = json.readTree(outbound.at("/messages/1/content").asText());
            assertEquals("demo-park", userMessage.at("/options/0/places/0/placeId").asText());
            assertFalse(userMessage.at("/options/0/places/0").has("latitude"));
            assertFalse(userMessage.has("text"));
            choice.set("8");
            assertEquals(503, assertThrows(ApiException.class,
                    () -> advisor.choose(List.of(first, second), conditions)).status().value());
        } finally {
            server.stop(0);
        }
    }
}
