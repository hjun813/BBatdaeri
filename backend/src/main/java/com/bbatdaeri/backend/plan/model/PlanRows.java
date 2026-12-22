package com.bbatdaeri.backend.plan.model;

import com.bbatdaeri.backend.plan.dto.PlanDtos.*;

import java.time.LocalDateTime;

public final class PlanRows {
    private PlanRows() {}

    public record RequestRow(String requestId, Context contextType, Outcome outcome, String conditionsJson,
                             LocalDateTime createdAt, String draftPlanId, LocalDateTime draftRegisteredAt) {}
    public record PlanRow(String planId, String parentPlanId, String summary, int totalMinutes, Integer extraTravelMinutes,
                          Integer returnTravelMinutes, LocalDateTime estimatedHomeAt, Integer estimatedCostKrw,
                          Integer extraBudgetMinutes) {}
    public record StepRow(int stepNo, String placeId, String name, String category, double latitude, double longitude,
                          LocalDateTime arriveAt, LocalDateTime leaveAt, int travelMinutesFromPrevious,
                          String recommendationReason, String eventSessionId, String imageUrl) {}
    public record ConfirmationRow(String planId, LocalDateTime confirmedAt, LocalDateTime completedAt) {}
    public record FeedbackRow(int satisfaction, String comment, LocalDateTime submittedAt) {}
    public record Candidate(String placeId, String name, String category, double latitude, double longitude, int stayMinutes, String sourceType, String foodType, String imageUrl) {}
    public record IdempotencyRow(String fingerprint, String responseJson) {}
}
