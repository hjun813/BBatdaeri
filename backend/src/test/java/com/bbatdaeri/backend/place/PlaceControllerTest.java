package com.bbatdaeri.backend.place;

import com.bbatdaeri.backend.config.SecurityConfig;
import com.bbatdaeri.backend.place.controller.PlaceController;
import com.bbatdaeri.backend.place.dto.PlaceSummaryResponse;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.place.model.Place;
import com.bbatdaeri.backend.place.model.PlaceHours;
import com.bbatdaeri.backend.place.service.PlaceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PlaceController.class, excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class)
@Import({SecurityConfig.class, PlaceService.class, PlaceControllerTest.FixtureConfiguration.class})
class PlaceControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void anonymousRequestIsRejected() throws Exception {
        mvc.perform(get("/api/v1/places/demo-bookshop"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"))
                .andExpect(jsonPath("$.traceId").value(not(emptyOrNullString())));
    }

    @Test
    void authenticatedRequestReturnsPlaceDetails() throws Exception {
        mvc.perform(get("/api/v1/places/demo-bookshop").with(user("test-user")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.placeId").value("demo-bookshop"))
                .andExpect(jsonPath("$.hours[0].lastEntryMinute").value(1230));
    }

    @Test
    void unknownPlaceReturnsTheSharedErrorFormat() throws Exception {
        mvc.perform(get("/api/v1/places/missing").with(user("test-user")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACE_NOT_FOUND"))
                .andExpect(jsonPath("$.traceId").value(not(emptyOrNullString())));
    }

    @Test
    void regionResolutionIsPublicAndReturnsAreaPrefix() throws Exception {
        mvc.perform(get("/api/v1/places/region").param("lat", "36.355").param("lng", "127.298"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.areaCode").value("KR_30200"))
                .andExpect(jsonPath("$.areaPrefix").value("KR_30"))
                .andExpect(jsonPath("$.provinceName").value("대전광역시"))
                .andExpect(jsonPath("$.districtName").value("유성구"));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureConfiguration {

        @Bean
        PlaceMapper placeMapper() {
            return new PlaceMapper() {
                @Override
                public Optional<Place> findActivePlace(String placeId) {
                    if (!placeId.equals("demo-bookshop")) {
                        return Optional.empty();
                    }
                    return Optional.of(new Place(placeId, "예시 독립서점", "CULTURE",
                            new BigDecimal("37.544100"), new BigDecimal("127.055300"), null));
                }

                @Override
                public List<PlaceHours> findHours(String placeId) {
                    return List.of(new PlaceHours(5, null, 720, 1260, 1230, false));
                }

                @Override
                public List<PlaceSummaryResponse> searchPlaces(String category, String areaCode, String areaPrefix,
                                                               String query, Double lat, Double lng, int limit) {
                    return List.of();
                }

                @Override
                public RegionRow findNearestRegion(double lat, double lng) {
                    return new RegionRow("KR_30200", "대전광역시", "유성구");
                }

                @Override
                public long countActiveNonEventPlaces() {
                    return 100L;
                }
            };
        }
    }
}
