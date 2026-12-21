package com.bbatdaeri.backend.routing;

import com.bbatdaeri.backend.plan.dto.PlanDtos.Coordinate;
import com.bbatdaeri.backend.routing.TmapWalkingClient.RoutePath;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/routes")
public class RoutePathController {
    private final TmapWalkingClient tmap;

    public RoutePathController(TmapWalkingClient tmap) {
        this.tmap = tmap;
    }

    @PostMapping("/path")
    public RoutePath path(@RequestBody PathRequest request) {
        return tmap.routePath(request.transport(), request.waypoints());
    }

    public record PathRequest(String transport, List<Coordinate> waypoints) {}
}
