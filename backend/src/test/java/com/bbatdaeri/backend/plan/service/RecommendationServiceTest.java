package com.bbatdaeri.backend.plan.service;

import com.bbatdaeri.backend.event.EventMapper;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.plan.dto.PlanDtos.*;
import com.bbatdaeri.backend.plan.mapper.PlanMapper;
import com.bbatdaeri.backend.plan.model.PlanRows.Candidate;
import com.bbatdaeri.backend.routing.TmapWalkingClient;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RecommendationServiceTest {

    @Test
    void reRecommendExcludesPreviouslyShownPlacesAndReturnsNextCandidates() {
        List<Candidate> pool = List.of(
                new Candidate("cafe-1", "카페 1", "FOOD", 37.5441, 127.0553, 30, "TOUR", "CAFE", null),
                new Candidate("cafe-2", "카페 2", "FOOD", 37.5443, 127.0555, 30, "TOUR", "CAFE", null),
                new Candidate("cafe-3", "카페 3", "FOOD", 37.5445, 127.0557, 30, "TOUR", "CAFE", null),
                new Candidate("cafe-4", "카페 4", "FOOD", 37.5447, 127.0559, 30, "TOUR", "CAFE", null),
                new Candidate("cafe-5", "카페 5", "FOOD", 37.5449, 127.0561, 30, "TOUR", "CAFE", null)
        );
        RecommendationService service = new RecommendationService(
                planMapper(pool), placeMapper(), null, eventMapper());

        Conditions conditions = new Conditions(
                Fatigue.MEDIUM, null, OffsetDateTime.parse("2027-01-08T18:00:00+09:00"),
                Transport.WALK, 120, null, List.of("CAFE"), null, 1, null, 60);
        Coordinate origin = new Coordinate(37.5440, 127.0550);
        Coordinate home = new Coordinate(37.5460, 127.0570);

        List<Plan> firstBatch = service.recommendAfterWorkOptions(conditions, origin, home, 3, Set.of(), Set.of());
        assertEquals(3, firstBatch.size());
        Set<String> firstIds = firstBatch.stream().map(p -> p.steps().getFirst().placeId()).collect(java.util.stream.Collectors.toSet());

        List<Plan> secondBatch = service.recommendAfterWorkOptions(conditions, origin, home, 3, Set.of(), firstIds);
        assertEquals(2, secondBatch.size());
        for (Plan plan : secondBatch) {
            assertFalse(firstIds.contains(plan.steps().getFirst().placeId()));
        }
    }

    @Test
    void exploreSelectedPlaceIsAlwaysIncludedInRecommendedCourse() {
        Candidate chosen = new Candidate("explore-pick", "직접 고른 맛집", "FOOD", 36.3550, 127.2980, 60, "TOUR", "RESTAURANT", null);
        Candidate nearbyRestaurant = new Candidate("nearby-restaurant", "근처 식당", "FOOD", 36.3551, 127.2981, 45, "TOUR", "RESTAURANT", null);
        Candidate nearbyCafe = new Candidate("nearby-cafe", "근처 카페", "FOOD", 36.3560, 127.2990, 45, "TOUR", "CAFE", null);
        RecommendationService service = new RecommendationService(
                planMapper(List.of(nearbyRestaurant, nearbyCafe, chosen)), placeMapper(), null, eventMapper());

        Conditions conditions = new Conditions(
                null, "KR_30200", OffsetDateTime.parse("2027-01-09T14:00:00+09:00"),
                Transport.WALK, 240, null, List.of(), null, 2, null, null);

        List<Plan> plans = service.recommend(conditions, null, null, null, "explore-pick");
        assertEquals(2, plans.getFirst().steps().size());
        assertTrue(plans.getFirst().steps().stream().anyMatch(s -> "nearby-cafe".equals(s.placeId())));
        for (Plan plan : plans) {
            assertTrue(plan.steps().stream().anyMatch(s -> "explore-pick".equals(s.placeId())),
                    "Every returned plan must include the Explore-selected place");
            assertFalse(plan.steps().stream().anyMatch(s -> "nearby-restaurant".equals(s.placeId())),
                    "A second restaurant cannot directly precede or follow the selected restaurant");
        }
    }

    private PlanMapper planMapper(List<Candidate> pool) {
        Map<String, Candidate> byId = pool.stream().collect(java.util.stream.Collectors.toMap(Candidate::placeId, c -> c));
        return (PlanMapper) Proxy.newProxyInstance(
                PlanMapper.class.getClassLoader(),
                new Class<?>[]{PlanMapper.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "candidates" -> {
                        @SuppressWarnings("unchecked")
                        Set<String> excluded = args[5] == null ? Set.of() : (Set<String>) args[5];
                        yield pool.stream().filter(c -> !excluded.contains(c.placeId())).toList();
                    }
                    case "candidate" -> byId.get(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private PlaceMapper placeMapper() {
        return (PlaceMapper) Proxy.newProxyInstance(
                PlaceMapper.class.getClassLoader(),
                new Class<?>[]{PlaceMapper.class},
                (proxy, method, args) -> "findHours".equals(method.getName()) ? List.of() : null);
    }

    private EventMapper eventMapper() {
        return (EventMapper) Proxy.newProxyInstance(
                EventMapper.class.getClassLoader(),
                new Class<?>[]{EventMapper.class},
                (proxy, method, args) -> List.of());
    }
}
