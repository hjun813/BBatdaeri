package com.bbatdaeri.backend.plan.dto;

import com.bbatdaeri.backend.plan.dto.PlanDtos.Context;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Feedback;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Outcome;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Coordinate;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class HistoryDtos {
    private HistoryDtos() {}

    public record SwapInput(@Schema(description = "교체 기준이 되는 코스 버전 ID") String basePlanId,
                            Coordinate origin, Coordinate returnTo) {}
    public record VersionItem(String planId, String parentPlanId, String summary, OffsetDateTime createdAt,
                              boolean confirmed) {}
    public record VersionPage(List<VersionItem> items, String nextCursor) {}

    public enum Speaker { USER, ASSISTANT }
    public record ChatEntry(long messageId, Speaker role, String text, Outcome outcome, String planId,
                            OffsetDateTime createdAt) {}
    public record ChatPage(List<ChatEntry> items, Long nextCursor) {}
    public record ChatSummary(String requestId, Context contextType, String lastMessage, OffsetDateTime updatedAt) {}

    public record CalendarEntry(String requestId, String planId, String summary, LocalDate visitDate,
                                OffsetDateTime completedAt, Feedback feedback) {}
    public record CalendarMonth(String month, List<CalendarEntry> items) {}
}
