package com.bbatdaeri.backend.place;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "BBATDAERI_MYSQL_TEST", matches = "true")
class PlaceMySqlIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void migratesMySqlAndReadsDemoPlaceThroughMvc() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/places/{placeId}'].get.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/places/{placeId}'].get.responses['401']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/places/{placeId}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));

        mvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection());

        mvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));

        mvc.perform(get("/api/v1/places/demo-bookshop").with(user("mysql-test-user")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("예시 독립서점"))
                .andExpect(jsonPath("$.hours[0].weekday").value(5))
                .andExpect(jsonPath("$.hours[2].closed").value(true));
    }
}
