package com.bbatdaeri.backend.commute;

import com.bbatdaeri.backend.plan.dto.PlanDtos.Category;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Transport;
import io.swagger.v3.oas.annotations.media.Schema;

public final class CommuteDtos {
    private CommuteDtos() {}

    public record Station(String stationId, String name, String lineName, String operatorName,
                          double latitude, double longitude) {}

    public record CommuteInput(@Schema(example = "S1102-0211") String workStationId,
                               @Schema(example = "S1102-0210") String homeStationId,
                               @Schema(example = "WALK") Transport transport, Category avoidCategory) {}

    public record Commute(Station workStation, Station homeStation, Transport transport, Category avoidCategory) {}

    public record Place(String name, String address, Double lat, Double lng) {
        Station asPoint() {
            return new Station(null, name, null, null, lat, lng);
        }
    }

    public enum AvoidTag { WAITING, NOISY_BAR, TRANSFERS, OUTDOOR_COLD }

    public record PlaceProfile(java.util.List<Place> places, Transport transport, java.util.List<AvoidTag> avoidTags) {
        Commute asCommute() {
            Category category = null;
            for (var tag : avoidTags) {
                category = switch (tag) {
                    case WAITING -> Category.FOOD;
                    case NOISY_BAR -> Category.RESTAURANT;
                    case OUTDOOR_COLD -> Category.OUTDOOR;
                    case TRANSFERS -> null;
                };
                if (category != null) break;
            }
            return new Commute(places.get(0).asPoint(), places.get(1).asPoint(), transport, category);
        }
    }
}
