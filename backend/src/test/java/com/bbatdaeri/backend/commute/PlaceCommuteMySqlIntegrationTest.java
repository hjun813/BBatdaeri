package com.bbatdaeri.backend.commute;

import com.bbatdaeri.backend.auth.mapper.AuthMapper;
import com.bbatdaeri.backend.commute.CommuteDtos.*;
import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Category;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Transport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("local")
@Transactional
@EnabledIfEnvironmentVariable(named = "BBATDAERI_MYSQL_TEST", matches = "true")
class PlaceCommuteMySqlIntegrationTest {
    @Autowired AuthMapper accounts;
    @Autowired CommuteService service;

    @Test
    void lastSaveChangesRecommendationAndRetainsBothProfiles() {
        String id = UUID.randomUUID().toString();
        accounts.insertUser(id, id + "@example.invalid", "unused", "commute-test");
        var stations = new CommuteInput("S1102-0211", "S1102-0210", Transport.WALK, null);
        var rail = service.save(id, stations);
        var work = new Place("직장", "서울", 37.54, 127.05);
        var home = new Place("집", "서울", 37.55, 127.06);
        var profile = new PlaceProfile(List.of(work, home), Transport.TRANSIT, List.of(AvoidTag.WAITING));
        service.savePlace(id, profile);
        assertEquals(profile, service.getPlace(id));
        assertEquals(rail, service.stations(id));
        var route = service.find(id);
        assertEquals(work.lat(), route.workStation().latitude());
        assertEquals(home.lng(), route.homeStation().longitude());
        assertEquals(Category.FOOD, route.avoidCategory());
        assertEquals(Transport.TRANSIT, route.transport());
        assertNull(service.find(UUID.randomUUID().toString()));
        service.save(id, stations);
        assertEquals(rail, service.find(id));
        assertEquals(profile, service.getPlace(id));
        assertThrows(ApiException.class, () -> service.savePlace(id,
                new PlaceProfile(List.of(home, home), Transport.WALK, List.of())));
    }
}
