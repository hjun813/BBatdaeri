package com.bbatdaeri.backend.plan.dto;

import com.bbatdaeri.backend.event.EventData.SessionInfo;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

public final class PlanDtos {
    private PlanDtos() {}

    public enum Context { AFTER_WORK, WEEKEND }
    public enum Fatigue { LOW, MEDIUM, HIGH }
    public enum Transport { WALK, TRANSIT, CAR }
    public enum State { DRAFT, CONFIRMED, COMPLETED }
    public enum Category { FOOD, RESTAURANT, CAFE, CULTURE, OUTDOOR, ATTRACTION, SHOPPING, MOVIE, PERFORMANCE }
    public enum Outcome { PLAN_READY, NO_MATCH, AWAITING_MESSAGE, NEEDS_INPUT }

    public record Coordinate(@Schema(example = "37.5441") Double latitude,
                             @Schema(example = "127.0553") Double longitude) {}

    public record RequestInput(@Schema(example = "AFTER_WORK") Context contextType,
                               @Schema(example = "MEDIUM") Fatigue fatigueLevel, Coordinate origin,
                               Coordinate returnTo, @Schema(example = "2027-01-08T17:30:00+09:00") OffsetDateTime visitAt,
                               Transport transport, @Schema(example = "120") Integer availableMinutes,
                               @Schema(example = "20000") Integer budgetLimitKrw,
                               @JsonInclude(JsonInclude.Include.NON_NULL) List<Category> preferredCategories,
                               @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(minimum = "1", maximum = "2", example = "1") Integer maxStops,
                               @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(allowableValues = {"30", "60", "90"})
                               Integer extraBudgetMinutes,
                               @JsonInclude(JsonInclude.Include.NON_NULL) List<String> excludePlaceIds) {
        public RequestInput(Context contextType, Fatigue fatigueLevel, Coordinate origin, Coordinate returnTo,
                            OffsetDateTime visitAt, Transport transport, Integer availableMinutes,
                            Integer budgetLimitKrw, List<Category> preferredCategories, Integer maxStops,
                            Integer extraBudgetMinutes) {
            this(contextType, fatigueLevel, origin, returnTo, visitAt, transport, availableMinutes,
                    budgetLimitKrw, preferredCategories, maxStops, extraBudgetMinutes, null);
        }
    }

    public record Conditions(Fatigue fatigueLevel, String areaCode, OffsetDateTime visitAt,
                             Transport transport, Integer availableMinutes, Integer budgetLimitKrw,
                             List<String> categories, Integer replaceStep, Integer maxStops, Category avoidCategory,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Integer extraBudgetMinutes) {}

    public record MessageInput(@Schema(example = "토요일 오후 2시에 성수에서 전시랑 카페 가고 싶어") String text,
                               String basePlanId, Coordinate origin, Coordinate returnTo,
                               @JsonInclude(JsonInclude.Include.NON_NULL) String includePlaceId) {
        public MessageInput(String text, String basePlanId, Coordinate origin, Coordinate returnTo) {
            this(text, basePlanId, origin, returnTo, null);
        }
    }
    public record ConfirmInput(String planId, String expectedPlanId) {}
    public record CompleteInput(String planId) {}
    public record FeedbackInput(@Schema(example = "5") Integer satisfaction,
                                @Schema(example = "이동 시간이 짧아서 좋았어요.") String comment) {}

    public record Step(int stepNo, String placeId, String name, String category, double latitude, double longitude,
                       OffsetDateTime arriveAt, OffsetDateTime leaveAt, int travelMinutesFromPrevious,
                       String recommendationReason,
                       @JsonInclude(JsonInclude.Include.NON_NULL) SessionInfo eventSession,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String imageUrl) {
        @JsonProperty(value = "plannedStayMinutes", access = JsonProperty.Access.READ_ONLY)
        public Long plannedStayMinutes() {
            return arriveAt == null || leaveAt == null ? null : ChronoUnit.MINUTES.between(arriveAt, leaveAt);
        }

        public Step(int stepNo, String placeId, String name, String category, double latitude, double longitude,
                    OffsetDateTime arriveAt, OffsetDateTime leaveAt, int travelMinutesFromPrevious,
                    String recommendationReason) {
            this(stepNo, placeId, name, category, latitude, longitude, arriveAt, leaveAt, travelMinutesFromPrevious,
                    recommendationReason, null, null);
        }

        public Step(int stepNo, String placeId, String name, String category, double latitude, double longitude,
                    OffsetDateTime arriveAt, OffsetDateTime leaveAt, int travelMinutesFromPrevious,
                    String recommendationReason, SessionInfo eventSession) {
            this(stepNo, placeId, name, category, latitude, longitude, arriveAt, leaveAt, travelMinutesFromPrevious,
                    recommendationReason, eventSession, null);
        }
    }
    public record Plan(String planId, String parentPlanId, String summary, int totalMinutes, Integer extraTravelMinutes,
                       Integer returnTravelMinutes, OffsetDateTime estimatedHomeAt, Integer estimatedCostKrw, List<Step> steps,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Integer extraBudgetMinutes) {}
    public record WalkingLeg(String from, String to, int walkSeconds, int distanceMeters) {}
    public record WalkingPreview(Outcome outcome, String provider, List<Step> steps, List<WalkingLeg> legs,
                                 Integer totalWalkingSeconds, Integer directWalkingSeconds, Integer extraWalkingSeconds,
                                 Integer totalMinutes, OffsetDateTime estimatedHomeAt) {}
    public record Confirmation(String planId, OffsetDateTime confirmedAt, OffsetDateTime completedAt) {}
    public record Feedback(int satisfaction, String comment, OffsetDateTime submittedAt) {}
    public record RequestResult(String requestId, State state, Outcome outcome, Conditions conditions, Plan plan,
                                @JsonInclude(JsonInclude.Include.NON_NULL) List<Plan> options) {
        public RequestResult(String requestId, State state, Outcome outcome, Conditions conditions, Plan plan) {
            this(requestId, state, outcome, conditions, plan, null);
        }
    }
    public record MessageResult(String requestId, Outcome outcome, String answer, List<String> missingFields, Plan plan) {}
    public record StateResult(State state, Confirmation confirmation) {}
    public record DraftInput(String planId) {}
    public record SavedDraft(Plan plan, Conditions conditions) {}
    public record RequestDetail(String requestId, Context contextType, State state, Outcome outcome, Conditions conditions,
                                Plan latestPlan, Plan confirmedPlan, Confirmation confirmation, Feedback feedback,
                                SavedDraft savedDraft) {}
    public record RequestItem(String requestId, Context contextType, State state, Outcome outcome,
                              String planId, OffsetDateTime createdAt, boolean draftRegistered) {}
    public record RequestPage(List<RequestItem> items, String nextCursor) {}
}
