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
}
