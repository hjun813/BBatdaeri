package com.bbatdaeri.backend.plan.controller;

import com.bbatdaeri.backend.plan.dto.PlanDtos.Feedback;
import com.bbatdaeri.backend.plan.dto.PlanDtos.FeedbackInput;
import com.bbatdaeri.backend.plan.service.PlanService;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/v1/plan-requests/{requestId}/feedback")
@Tag(name = "완료 피드백")
@SecurityRequirement(name = "bearerAuth")
public class FeedbackController {
    private final PlanService plans;

    public FeedbackController(PlanService plans) {
        this.plans = plans;
    }

    @PutMapping
    @Operation(summary = "완료 코스 만족도 제출")
    public Feedback create(Principal user, @PathVariable String requestId, @RequestBody FeedbackInput input) {
        return plans.createFeedback(user.getName(), requestId, input);
    }

    @GetMapping
    @Operation(summary = "제출한 피드백 조회")
    public Feedback read(Principal user, @PathVariable String requestId) {
        return plans.readFeedback(user.getName(), requestId);
    }

    @PatchMapping
    @Operation(summary = "만족도 또는 의견 수정", description = "comment를 null로 보내면 기존 의견이 지워집니다.")
    public Feedback update(Principal user, @PathVariable String requestId,
                           @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
                                   schema = @Schema(implementation = FeedbackInput.class)))
                           @RequestBody JsonNode input) {
        return plans.updateFeedback(user.getName(), requestId, input);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "피드백 삭제")
    public void delete(Principal user, @PathVariable String requestId) {
        plans.deleteFeedback(user.getName(), requestId);
    }
}
