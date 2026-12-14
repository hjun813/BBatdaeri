package com.bbatdaeri.backend.plan.controller;

import com.bbatdaeri.backend.plan.dto.HistoryDtos.*;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Plan;
import com.bbatdaeri.backend.plan.service.PlanHistoryService;
import com.bbatdaeri.backend.plan.service.PlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "일정 버전·채팅 이력·월간 기록")
@SecurityRequirement(name = "bearerAuth")
public class PlanHistoryController {
    private final PlanHistoryService history;
    private final PlanService plans;

    public PlanHistoryController(PlanHistoryService history, PlanService plans) {
        this.history = history;
        this.plans = plans;
    }

    @GetMapping("/plan-requests/{requestId}/versions")
    @Operation(summary = "내 일정 버전 목록", description = "다음 페이지는 nextCursor를 cursor에 넣어 조회합니다.")
    public VersionPage versions(Principal user, @PathVariable String requestId,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(defaultValue = "20") int limit) {
        return history.versions(user.getName(), requestId, cursor, limit);
    }

    @GetMapping("/plan-requests/{requestId}/versions/{planId}")
    @Operation(summary = "과거 일정 버전 상세 조회")
    public Plan version(Principal user, @PathVariable String requestId, @PathVariable String planId) {
        return plans.version(user.getName(), requestId, planId);
    }

    @GetMapping("/chats")
    @Operation(summary = "내 대화 목록", description = "마지막 메시지 기준 최신순으로 조회합니다.")
    public List<ChatSummary> chats(Principal user, @RequestParam(defaultValue = "20") int limit) {
        return history.chats(user.getName(), limit);
    }

    @GetMapping("/plan-requests/{requestId}/messages")
    @Operation(summary = "내 추천 요청의 대화 이력", description = "다음 페이지는 nextCursor를 cursor에 넣어 조회합니다.")
    public ChatPage messages(Principal user, @PathVariable String requestId, @RequestParam(defaultValue = "0") long cursor,
                             @RequestParam(defaultValue = "50") int limit) {
        return history.messages(user.getName(), requestId, cursor, limit);
    }

    @GetMapping("/calendar")
    @Operation(summary = "한 달 동안 완료한 일정과 후기", description = "한국 시간 기준 완료일로 월을 구분합니다.")
    public CalendarMonth calendar(Principal user, @RequestParam @Parameter(example = "2026-12") String month) {
        return history.month(user.getName(), month);
    }
}
