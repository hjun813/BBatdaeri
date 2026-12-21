package com.bbatdaeri.backend.plan.controller;

import com.bbatdaeri.backend.auth.service.JwtService;
import com.bbatdaeri.backend.plan.dto.PlanDtos.*;
import com.bbatdaeri.backend.plan.dto.HistoryDtos.SwapInput;
import com.bbatdaeri.backend.plan.service.PlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api/v1/plan-requests")
@Tag(name = "코스 추천·채팅·확정")
@SecurityRequirement(name = "bearerAuth")
public class PlanController {
    private final PlanService plans;

    public PlanController(PlanService plans) {
        this.plans = plans;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "퇴근 코스 추천 또는 주말 채팅 시작")
    public RequestResult create(
            @AuthenticationPrincipal JwtService.Session session,
            @Parameter(description = "퇴근 추천의 최대 코스 개수 (1~3)", example = "3")
            @RequestParam(defaultValue = "1") int optionCount,
            @Parameter(description = "동일 작업을 재전송할 때는 같은 키를 사용합니다.", example = "swagger-recommend-1")
            @RequestHeader("Idempotency-Key") String key,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
                    schema = @Schema(implementation = RequestInput.class), examples = {
                    @ExampleObject(name = "퇴근 추천", value = """
                            {"contextType":"AFTER_WORK","fatigueLevel":"MEDIUM",
                             "origin":{"latitude":37.5441,"longitude":127.0553},
                             "returnTo":{"latitude":37.5500,"longitude":127.0600},
                             "visitAt":"2027-01-08T17:30:00+09:00","transport":"WALK","availableMinutes":120}
                            """),
                    @ExampleObject(name = "성동구 식사 한 곳", value = """
                            {"contextType":"AFTER_WORK","fatigueLevel":"HIGH",
                             "origin":{"latitude":37.543229,"longitude":127.054854},
                             "visitAt":"2027-01-08T18:00:00+09:00","transport":"WALK","availableMinutes":90,
                             "preferredCategories":["FOOD"],"maxStops":1}
                            """),
                    @ExampleObject(name = "저장 동선으로 식당 한 곳", value = """
                            {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","transport":"WALK",
                             "preferredCategories":["RESTAURANT"],"maxStops":1,"availableMinutes":120}
                            """),
                    @ExampleObject(name = "영화 회차와 식사", value = """
                            {"contextType":"AFTER_WORK","fatigueLevel":"MEDIUM",
                             "origin":{"latitude":37.5441,"longitude":127.0553},
                             "visitAt":"2027-01-08T18:00:00+09:00","transport":"WALK","availableMinutes":240,
                             "preferredCategories":["RESTAURANT","MOVIE"],"maxStops":2}
                            """),
                    @ExampleObject(name = "주말 채팅 시작", value = """
                            {"contextType":"WEEKEND"}
                            """)
            }))
            @RequestBody RequestInput input) {
        return plans.create(session, key, input, optionCount);
    }

    @PostMapping("/walking-preview")
    @Operation(summary = "TMAP 도보 시간으로 퇴근 코스 미리보기",
            description = "출발지에서 장소를 거쳐 집에 가는 구간과 직행 시간을 조회합니다. 이 요청은 일정을 저장하지 않습니다.")
    public ResponseEntity<WalkingPreview> walkingPreview(Principal user,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
                    schema = @Schema(implementation = RequestInput.class),
                    examples = {
                    @ExampleObject(name = "저장 동선으로 식당 한 곳", value = """
                            {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","transport":"WALK",
                             "preferredCategories":["RESTAURANT"],"maxStops":1,"availableMinutes":120}
                            """),
                    @ExampleObject(name = "출발지 → 음식점 → 집", value = """
                            {"contextType":"AFTER_WORK","fatigueLevel":"HIGH","transport":"WALK",
                             "origin":{"latitude":37.543000,"longitude":127.054800},
                             "returnTo":{"latitude":37.548500,"longitude":127.052400},
                             "preferredCategories":["FOOD"],"maxStops":1,"availableMinutes":120}
                            """)}))
            @RequestBody RequestInput input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(plans.walkingPreview(user.getName(), input));
    }

    @GetMapping
    @Operation(summary = "내 추천 요청 목록 조회", description = "상태를 생략하면 확정·완료 일정을 조회합니다.")
    public RequestPage list(Principal user, @RequestParam(required = false) State state,
                            @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return plans.list(user.getName(), state, cursor, limit);
    }

    @GetMapping("/{requestId}")
    @Operation(summary = "최근 추천·확정 버전·완료·피드백 조회")
    public RequestDetail detail(Principal user, @PathVariable String requestId) {
        return plans.detail(user.getName(), requestId);
    }

    @PutMapping("/{requestId}/draft")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "선택한 추천 버전을 월간 충전 기록에 초안으로 등록")
    public void registerDraft(Principal user, @PathVariable String requestId, @RequestBody DraftInput input) {
        plans.registerDraft(user.getName(), requestId, input.planId());
    }

    @PatchMapping("/{requestId}")
    @Operation(summary = "퇴근 초안의 피로도·추천 조건 수정")
    public RequestResult update(Principal user, @PathVariable String requestId,
                                @Parameter(example = "swagger-revise-1") @RequestHeader("Idempotency-Key") String key,
                                @RequestBody RequestInput input) {
        return plans.update(user.getName(), requestId, key, input);
    }

    @DeleteMapping("/{requestId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "추천 일정 삭제", description = "현재 일정 상태가 expectedState와 일치해야 합니다.")
    public void delete(Principal user, @PathVariable String requestId,
                       @RequestParam(defaultValue = "DRAFT") State expectedState) {
        plans.deleteRequest(user.getName(), requestId, expectedState);
    }

    @PostMapping("/{requestId}/steps/{stepNo}/swap")
    @Operation(summary = "한 방문 장소만 교체", description = "선택한 버전에서 지정한 순서의 장소를 같은 유형으로 교체합니다.")
    public RequestResult swap(Principal user, @PathVariable String requestId, @PathVariable int stepNo,
                              @Parameter(example = "swagger-step-swap-1") @RequestHeader("Idempotency-Key") String key,
                              @RequestBody SwapInput input) {
        return plans.swap(user.getName(), requestId, stepNo, key, input);
    }

    @PostMapping("/{requestId}/messages")
    @Operation(summary = "AI 채팅으로 퇴근 코스 수정 또는 주말 코스 추천")
    public MessageResult message(
            Principal user, @PathVariable String requestId,
            @Parameter(example = "swagger-message-1") @RequestHeader("Idempotency-Key") String key,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(
                    schema = @Schema(implementation = MessageInput.class), examples = {
                    @ExampleObject(name = "퇴근 코스 수정", value = """
                            {"text":"산책 한 곳으로 바꿔줘","basePlanId":"기존 planId",
                             "origin":{"latitude":37.5441,"longitude":127.0553},
                             "returnTo":{"latitude":37.5500,"longitude":127.0600}}
                            """),
                    @ExampleObject(name = "식당만 교체하고 나머지 유지", value = """
                            {"text":"식당만 바꿔줘","basePlanId":"기존 planId"}
                            """),
                    @ExampleObject(name = "주말 코스 추천", value = """
                            {"text":"2027-01-09 토요일 오후 2시에 성수에서 전시랑 카페 가고 싶어"}
                            """)
            }))
            @RequestBody MessageInput input) {
        return plans.message(user.getName(), requestId, key, input);
    }

    @PutMapping("/{requestId}/confirmation")
    @Operation(summary = "선택한 버전 확정", description = "최초 확정은 expectedPlanId를 null로, 변경 시에는 현재 확정 버전 ID로 보냅니다.")
    public StateResult confirm(Principal user, @PathVariable String requestId, @RequestBody ConfirmInput input) {
        return plans.confirm(user.getName(), requestId, input);
    }

    @DeleteMapping("/{requestId}/confirmation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "일정 확정을 취소하고 초안으로 되돌리기")
    public void cancelConfirmation(Principal user, @PathVariable String requestId, @RequestParam String expectedPlanId) {
        plans.cancelConfirmation(user.getName(), requestId, expectedPlanId);
    }

    @PutMapping("/{requestId}/completion")
    @Operation(summary = "확정 코스 이용 완료")
    public StateResult complete(Principal user, @PathVariable String requestId, @RequestBody CompleteInput input) {
        return plans.complete(user.getName(), requestId, input);
    }

    @DeleteMapping("/{requestId}/completion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "이용 완료를 취소하고 확정 일정으로 되돌리기")
    public void cancelCompletion(Principal user, @PathVariable String requestId,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime expectedCompletedAt) {
        plans.cancelCompletion(user.getName(), requestId, expectedCompletedAt);
    }
}
