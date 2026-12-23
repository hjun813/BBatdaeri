package com.bbatdaeri.backend.plan.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bbatdaeri.backend.auth.mapper.AuthMapper;
import com.bbatdaeri.backend.auth.service.JwtService;
import com.bbatdaeri.backend.commute.CommuteDtos.Station;
import com.bbatdaeri.backend.commute.CommuteService;
import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.event.EventData.SessionInfo;
import com.bbatdaeri.backend.event.EventData.Status;
import com.bbatdaeri.backend.event.EventMapper;
import com.bbatdaeri.backend.plan.dto.HistoryDtos.SwapInput;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Category;
import com.bbatdaeri.backend.plan.dto.PlanDtos.CompleteInput;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Conditions;
import com.bbatdaeri.backend.plan.dto.PlanDtos.ConfirmInput;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Confirmation;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Context;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Coordinate;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Fatigue;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Feedback;
import com.bbatdaeri.backend.plan.dto.PlanDtos.FeedbackInput;
import com.bbatdaeri.backend.plan.dto.PlanDtos.MessageInput;
import com.bbatdaeri.backend.plan.dto.PlanDtos.MessageResult;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Outcome;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Plan;
import com.bbatdaeri.backend.plan.dto.PlanDtos.RequestDetail;
import com.bbatdaeri.backend.plan.dto.PlanDtos.RequestInput;
import com.bbatdaeri.backend.plan.dto.PlanDtos.RequestItem;
import com.bbatdaeri.backend.plan.dto.PlanDtos.RequestPage;
import com.bbatdaeri.backend.plan.dto.PlanDtos.SavedDraft;
import com.bbatdaeri.backend.plan.dto.PlanDtos.RequestResult;
import com.bbatdaeri.backend.plan.dto.PlanDtos.State;
import com.bbatdaeri.backend.plan.dto.PlanDtos.StateResult;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Step;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Transport;
import com.bbatdaeri.backend.plan.dto.PlanDtos.WalkingPreview;
import com.bbatdaeri.backend.plan.mapper.PlanHistoryMapper;
import com.bbatdaeri.backend.plan.mapper.PlanMapper;
import com.bbatdaeri.backend.plan.model.PlanRows.Candidate;
import com.bbatdaeri.backend.plan.model.PlanRows.ConfirmationRow;
import com.bbatdaeri.backend.plan.model.PlanRows.FeedbackRow;
import com.bbatdaeri.backend.plan.model.PlanRows.IdempotencyRow;
import com.bbatdaeri.backend.plan.model.PlanRows.PlanRow;
import com.bbatdaeri.backend.plan.model.PlanRows.RequestRow;
import com.bbatdaeri.backend.plan.model.PlanRows.StepRow;
import static com.bbatdaeri.backend.plan.service.RecommendationService.LOCAL_ZONE;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class PlanService {
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[!-~]{1,100}");
    private final PlanMapper mapper;
    private final AuthMapper accounts;
    private final RecommendationService recommendations;
    private final ChatConditions chat;
    private final ChatAdvisor advisor;
    private final JwtService jwt;
    private final ObjectMapper json;
    private final CommuteService commutes;
    private final PlanHistoryMapper history;
    private final EventMapper events;

    public PlanService(PlanMapper mapper, AuthMapper accounts, RecommendationService recommendations,
    ChatConditions chat, ChatAdvisor advisor, JwtService jwt, ObjectMapper json,
    CommuteService commutes, PlanHistoryMapper history, EventMapper events) {
        this.mapper = mapper;
        this.accounts = accounts;
        this.recommendations = recommendations;
        this.chat = chat;
        this.advisor = advisor;
        this.jwt = jwt;
        this.json = json;
        this.commutes = commutes;
        this.history = history;
        this.events = events;
    }

    @Transactional
    public RequestResult create(JwtService.Session session, String key, RequestInput input, int optionCount) {
        if (optionCount < 1 || optionCount > 3) {
            throw ApiException.invalid("optionCount는 1~3이어야 합니다.");
        }
        Object fingerprintInput = optionCount == 1 ? input : new CreateOptions(input, optionCount);
        return idempotent(session.userId(), "create", key, fingerprintInput, RequestResult.class, () -> {
            if (input.contextType() == null) {
                throw ApiException.invalid("contextType을 선택해 주세요.");
            }
            boolean weekend = input.contextType() == Context.WEEKEND;
            RouteInput route = weekend ? null : route(session.userId(), input.origin(), input.returnTo(), input.extraBudgetMinutes() != null);
            Conditions conditions = weekend
                    ? new Conditions(null, null, null, Transport.WALK, 240, null, List.of(), null, null, null, null)
                    : afterWork(input, null, route);
            Set<String> excludedPlaces = sanitizeExcluded(input.excludePlaceIds());
            List<Plan> options = weekend ? List.of()
                    : recommendations.recommendAfterWorkOptions(
                            conditions,
                            route.origin(),
                            route.returnTo(),
                            optionCount,
                            optionCount > 1 ? new HashSet<>(mapper.recentPlaceIds(session.userId(), 7)) : Set.of(),
                            excludedPlaces);
            Plan plan = first(options);
            Outcome result = weekend ? Outcome.AWAITING_MESSAGE : outcome(plan);
            String id = UUID.randomUUID().toString();
            mapper.insertRequest(id, session.sessionId(), input.contextType(), conditions, utc(conditions.visitAt()),
                    encode(conditions), result);
            // Save the highest-ranked plan last so the latest-plan endpoint still returns it.
            for (Plan option : options.reversed()) {
                savePlan(id, option, conditions);
            }
            return new RequestResult(id, State.DRAFT, result, conditions, plan,
                    !weekend && optionCount > 1 ? options : null);
        });
    }

    private record CreateOptions(RequestInput input, int optionCount) {}

    private Set<String> sanitizeExcluded(List<String> excludePlaceIds) {
        if (excludePlaceIds == null || excludePlaceIds.isEmpty()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (String id : excludePlaceIds) {
            if (id != null && !id.isBlank()) {
                result.add(id.strip());
                if (result.size() >= 200) {
                    break;
                }
            }
        }
        return result;
    }

    public WalkingPreview walkingPreview(String userId, RequestInput input) {
        if (input.contextType() != Context.AFTER_WORK || (input.transport() != null && input.transport() != Transport.WALK)) {
            throw ApiException.invalid("도보 미리보기는 AFTER_WORK와 WALK에 사용할 수 있습니다.");
        }
        RouteInput route = route(userId, input.origin(), input.returnTo(), true);
        Conditions conditions = afterWork(input, null, new RouteInput(route.origin(), route.returnTo(), Transport.WALK,
                route.avoidCategory()));
        return recommendations.previewWalking(conditions, route.origin(), route.returnTo());
    }

    @Transactional(readOnly = true)
    public RequestPage list(String userId, State desired, String cursor, int limit) {
        if (limit < 1 || limit > 100) {
            throw ApiException.invalid("limit은 1~100이어야 합니다.");
        }
        RequestRow anchor = cursor == null ? null : owned(userId, cursor, false);
        var rows = mapper.list(userId, desired == null ? null : desired.name(), anchor, limit + 1);
        var items = rows.stream().limit(limit).map(row -> {
            ConfirmationRow confirmed = mapper.confirmation(row.requestId());
            String planId = confirmed != null ? confirmed.planId() : row.draftPlanId();
            return new RequestItem(row.requestId(), row.contextType(), state(confirmed), row.outcome(),
                    planId, outputTime(row.createdAt()), confirmed == null && row.draftRegisteredAt() != null);
        }).toList();
        return new RequestPage(items, rows.size() > limit ? items.getLast().requestId() : null);
    }

    @Transactional(readOnly = true)
    public RequestDetail detail(String userId, String requestId) {
        RequestRow row = owned(userId, requestId, false);
        var confirmed = mapper.confirmation(requestId);
        State current = state(confirmed);
        Plan latest = assemble(mapper.latestPlan(requestId));
        SavedDraft savedDraft = null;
        if (current == State.DRAFT && row.draftRegisteredAt() != null) {
            String draftPlanId = row.draftPlanId();
            Plan draftPlan = latest != null && draftPlanId.equals(latest.planId()) ? latest
                    : assemble(mapper.findPlan(requestId, draftPlanId));
            Conditions draftConditions = decode(mapper.planConditions(requestId, draftPlanId), Conditions.class);
            savedDraft = new SavedDraft(draftPlan, draftConditions);
        }
        return new RequestDetail(requestId, row.contextType(), current, row.outcome(), conditions(row),
                latest, confirmed == null ? null
                : assemble(mapper.findPlan(requestId, confirmed.planId())), confirmation(confirmed),
                current == State.COMPLETED ? feedback(mapper.feedback(requestId)) : null, savedDraft);
    }

    @Transactional
    public void registerDraft(String userId, String requestId, String planId) {
        owned(userId, requestId, true);
        if (mapper.confirmation(requestId) != null) {
            throw conflict("확정하거나 완료한 일정은 초안으로 등록할 수 없습니다.");
        }
        requirePlan(requestId, planId);
        mapper.registerDraft(requestId, planId);
    }

    @Transactional(readOnly = true)
    public Plan version(String userId, String requestId, String planId) {
        owned(userId, requestId, false);
        return requirePlan(requestId, planId);
    }

    @Transactional
    public RequestResult swap(String userId, String requestId, int stepNo, String key, SwapInput input) {
        owned(userId, requestId, false);
        return idempotent(userId, "swap:" + requestId + ":" + stepNo, key, input, RequestResult.class, () -> {
            RequestRow row = owned(userId, requestId, true);
            requireAfterWork(row);
            State current = state(mapper.confirmation(requestId));
            if (current == State.COMPLETED) {
                throw conflict("완료한 코스는 수정할 수 없습니다.");
            }
            Plan base = requirePlan(requestId, input.basePlanId());
            if (stepNo < 1 || stepNo > base.steps().size()) {
                throw ApiException.invalid("코스에 포함된 방문 순서를 입력해 주세요.");
            }
            String category = stepCategory(base.steps().get(stepNo - 1));
            Conditions saved = decode(mapper.planConditions(requestId, base.planId()), Conditions.class);
            RouteInput route = route(userId, input.origin(), input.returnTo(), saved.extraBudgetMinutes() != null);
            Conditions proposed = replacement(saved, List.of(category), stepNo, base.steps().size());
            Plan revised = first(recommendations.recommendReplacement(proposed, route.origin(), route.returnTo(),
                    base, mapper.shownPlaces(requestId, stepNo)));
            if (revised == null) {
                return new RequestResult(requestId, current, Outcome.NO_MATCH, saved, null);
            }
            Conditions stored = replacement(saved, saved.categories(), null, saved.maxStops());
            savePlan(requestId, revised, stored);
            updateRequest(requestId, stored, Outcome.PLAN_READY);
            return new RequestResult(requestId, current, Outcome.PLAN_READY, stored, revised);
        });
    }

    @Transactional
    public RequestResult update(String userId, String requestId, String key, RequestInput input) {
        return idempotent(userId, "update:" + requestId, key, input, RequestResult.class, () -> {
            RequestRow row = owned(userId, requestId, true);
            requireAfterWork(row);
            if (mapper.confirmation(requestId) != null) {
                throw conflict("확정 전 퇴근 요청만 조건을 수정할 수 있습니다.");
            }
            if (input.contextType() != null && input.contextType() != Context.AFTER_WORK) {
                throw ApiException.invalid("추천 요청의 유형은 변경할 수 없습니다.");
            }
            Conditions saved = conditions(row);
            RouteInput route = route(userId, input.origin(), input.returnTo(),
                    saved.extraBudgetMinutes() != null || input.extraBudgetMinutes() != null);
            Conditions updated = afterWork(input, saved, route);
            Plan previous = assemble(mapper.latestPlan(requestId));
            Plan plan = first(recommendations.recommend(updated, route.origin(), route.returnTo(), previous));
            Outcome result = outcome(plan);
            if (plan == null && updated.extraBudgetMinutes() != null) {
                return new RequestResult(requestId, State.DRAFT, result, saved, null);
            }
            savePlan(requestId, plan, updated);
            updateRequest(requestId, updated, result);
            return new RequestResult(requestId, State.DRAFT, result, updated, plan);
        });
    }

    @Transactional
    public void deleteRequest(String userId, String requestId, State expectedState) {
        owned(userId, requestId, true);
        if (state(mapper.confirmation(requestId)) != expectedState) {
            throw conflict("일정 상태가 변경되었습니다. 상세보기를 새로고침한 뒤 다시 시도해 주세요.");
        }
        history.deleteMessages(requestId);
        mapper.deleteRequest(requestId);
    }

    @Transactional
    public MessageResult message(String userId, String requestId, String key, MessageInput input) {
        owned(userId, requestId, false);
        return idempotent(userId, "chat:" + requestId, key, input, MessageResult.class, () -> {
            MessageResult reply = respondToMessage(userId, requestId, input);
            history.appendTurn(requestId, input.text().strip(), reply.answer(), reply.outcome(),
                    reply.plan() == null ? null : reply.plan().planId());
            return reply;
        });
    }

    private MessageResult respondToMessage(String userId, String requestId, MessageInput input) {
        RequestRow row = owned(userId, requestId, true);
        if (input.text() == null || input.text().isBlank() || input.text().length() > 1000) {
            throw ApiException.invalid("text를 1~1000자로 입력해 주세요.");
        }
        Plan base = null;
        RouteInput route = null;
        Conditions previous = conditions(row);
        if (row.contextType() == Context.AFTER_WORK) {
            if (state(mapper.confirmation(requestId)) == State.COMPLETED) {
                throw conflict("완료한 코스는 수정할 수 없습니다.");
            }
            base = requirePlan(requestId, input.basePlanId());
            previous = decode(mapper.planConditions(requestId, base.planId()), Conditions.class);
            route = route(userId, input.origin(), input.returnTo(), previous.extraBudgetMinutes() != null);
        } else if (input.basePlanId() != null) {
            base = requirePlan(requestId, input.basePlanId());
        } else {
            base = assemble(mapper.latestPlan(requestId));
        }

        Conditions next = chat.apply(previous, input, row.contextType());
        Integer requestedStops = chat.requestedStops(input.text());
        ChatAdvisor.AgentIntent intent = advisor.understandIntent(input.text(), previous, base, row.contextType());
        if (intent != null && intent.chatOnly() && intent.directReply() != null) {
            return new MessageResult(requestId, Outcome.NEEDS_INPUT, intent.directReply(), List.of(), null);
        }
        if (intent != null) {
            String mergedArea = next.areaCode();
            if (intent.areaHint() != null) {
                String fromHint = chat.resolveAreaOrDefault(intent.areaHint(), null);
                if (fromHint != null) mergedArea = fromHint;
            }
            List<String> mergedCats = next.categories();
            if (!intent.categories().isEmpty()) {
                var intentCategories = new java.util.LinkedHashSet<>(intent.categories());
                if (intentCategories.contains(Category.FOOD.name())
                        && !intentCategories.contains(Category.RESTAURANT.name())
                        && !intentCategories.contains(Category.CAFE.name())) {
                    var foodTypes = next.categories().stream()
                            .filter(category -> category.equals(Category.RESTAURANT.name()) || category.equals(Category.CAFE.name()))
                            .toList();
                    if (!foodTypes.isEmpty()) {
                        intentCategories.remove(Category.FOOD.name());
                        intentCategories.addAll(foodTypes);
                    }
                }
                if (intent.additiveCategories() && previous.categories() != null && !previous.categories().isEmpty()) {
                    var set = new java.util.LinkedHashSet<String>(previous.categories());
                    set.addAll(intentCategories);
                    mergedCats = List.copyOf(set);
                } else {
                    mergedCats = List.copyOf(intentCategories);
                }
            }
            Integer mergedReplace = next.replaceStep() != null ? next.replaceStep()
                    : (row.contextType() == Context.AFTER_WORK ? intent.replaceStep() : null);
            Integer mergedWindow = next.extraBudgetMinutes() == null && intent.availableMinutes() != null
                    ? intent.availableMinutes() : next.availableMinutes();
            Integer mergedStops = requestedStops == null && intent.maxStops() != null ? intent.maxStops() : next.maxStops();
            OffsetDateTime mergedVisit = next.visitAt();
            if (mergedVisit == null && intent.dateHint() != null) {
                LocalDate today = LocalDate.now(LOCAL_ZONE);
                mergedVisit = switch (intent.dateHint()) {
                    case "TODAY_EVENING" -> today.atTime(18, 30).atZone(LOCAL_ZONE).toOffsetDateTime();
                    case "TOMORROW" -> today.plusDays(1).atTime(14, 0).atZone(LOCAL_ZONE).toOffsetDateTime();
                    case "SUNDAY" -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(14, 0).atZone(LOCAL_ZONE).toOffsetDateTime();
                    default -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)).atTime(14, 0).atZone(LOCAL_ZONE).toOffsetDateTime();
                };
            }
            next = new Conditions(next.fatigueLevel(), mergedArea, mergedVisit, next.transport(),
                    mergedWindow, next.budgetLimitKrw(), mergedCats, mergedReplace, mergedStops, next.avoidCategory(), next.extraBudgetMinutes());
        }
        if (base != null && next.replaceStep() == null && chat.describesReplacement(input.text())) {
            Integer byName = chat.mentionedStep(input.text(), base);
            if (byName != null) {
                next = replacement(next, next.categories(), byName, base.steps().size());
            }
        }
        Category namedTarget = base != null && row.contextType() == Context.AFTER_WORK
                ? chat.namedReplacement(input.text()) : null;
        if (namedTarget != null) {
            List<Integer> steps = new ArrayList<>();
            for (Step step : base.steps()) {
                if (namedTarget.name().equals(stepCategory(step))
                        && (next.replaceStep() == null || next.replaceStep() == step.stepNo())) {
                    steps.add(step.stepNo());
                }
            }
            if (steps.size() != 1) {
                return new MessageResult(requestId, Outcome.NEEDS_INPUT,
                        "교체할 식당이나 카페를 하나로 정할 수 없어요. 바꿀 장소의 순서를 알려 주세요.",
                        List.of("stepNo"), null);
            }
            next = replacement(next, List.of(namedTarget.name()), steps.getFirst(), base.steps().size());
        }
        if (row.contextType() == Context.WEEKEND) {
            Integer stops = next.maxStops();
            if (stops == null && next.availableMinutes() != null && next.availableMinutes() >= 210) {
                stops = Math.min(4, Math.max(3, next.availableMinutes() / 60));
            }
            boolean hasIntent = (next.categories() != null && !next.categories().isEmpty())
                    || next.areaCode() != null
                    || next.visitAt() != null
                    || next.maxStops() != null
                    || next.availableMinutes() != null;
            if (hasIntent) {
                String resolvedArea = next.areaCode();
                if (resolvedArea == null) {
                    var commuteRow = commutes.find(userId);
                    if (commuteRow != null && commuteRow.workStation() != null) {
                        resolvedArea = chat.resolveAreaOrDefault(commuteRow.workStation().name(), "SEOUL_SEONGDONG");
                    } else {
                        resolvedArea = "SEOUL_SEONGDONG";
                    }
                }
                OffsetDateTime resolvedVisit = next.visitAt() != null
                        ? next.visitAt()
                        : LocalDate.now(LOCAL_ZONE).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
                                .atTime(14, 0).atZone(LOCAL_ZONE).toOffsetDateTime();
                next = new Conditions(next.fatigueLevel(), resolvedArea, resolvedVisit,
                        next.transport(), next.availableMinutes(), next.budgetLimitKrw(),
                        next.categories(), next.replaceStep(), stops, next.avoidCategory(), null);
            }
        }
        List<String> missing = new ArrayList<>();
        if (row.contextType() == Context.WEEKEND && next.areaCode() == null) {
            missing.add("area");
        }
        if (next.visitAt() == null) {
            missing.add("visitAt");
        }
        if (!missing.isEmpty()) {
            updateRequest(requestId, next, Outcome.NEEDS_INPUT);
            String fallbackPrompt = missing.size() == 2
                    ? "어느 동네에서 어떤 분위기(카페, 전시, 산책, 맛집)로 쉬고 싶으신가요? 예: '토요일 성수 전시·카페'처럼 편하게 말씀해 주세요!"
                    : missing.contains("area")
                        ? "어느 동네로 모실까요? (예: 성수, 강남, 홍대, 연남, 잠실)"
                        : "언제 방문하실 예정인가요? (예: 오늘 퇴근 후, 토요일 오후 2시)";
            String prompt = advisor.conversationalReply(input.text(), "부족한 조건: " + String.join(", ", missing), fallbackPrompt);
            return new MessageResult(requestId, Outcome.NEEDS_INPUT, prompt, missing, null);
        }
        if (next.replaceStep() != null && base != null && next.replaceStep() > base.steps().size()) {
            return new MessageResult(requestId, Outcome.NEEDS_INPUT, "현재 코스에 있는 장소 순서를 알려 주세요.",
                    List.of("stepNo"), null);
        }
        if (next.extraBudgetMinutes() != null && next.maxStops() != null && next.maxStops() > 1) {
            return new MessageResult(requestId, Outcome.NEEDS_INPUT,
                    "이 퇴근 코스는 한 곳만 들러요. 바꾸고 싶은 장소 유형을 알려 주세요.", List.of("preference"), null);
        }
        if (row.contextType() == Context.AFTER_WORK && next.replaceStep() == null
                && equivalent(previous, next) && !chat.describesChange(input.text())) {
            return new MessageResult(requestId, Outcome.NEEDS_INPUT,
                    "바꿀 장소 유형, 방문 시간, 가용 시간이나 이동수단을 알려 주세요.", List.of("preference"), null);
        }
        boolean weekend = row.contextType() == Context.WEEKEND;
        String requiredPlaceId = input.includePlaceId() == null || input.includePlaceId().isBlank()
                ? null : input.includePlaceId().strip();
        if (requiredPlaceId != null && weekend) {
            String requiredArea = mapper.placeAreaCode(requiredPlaceId);
            if (requiredArea != null && !requiredArea.isBlank()) {
                next = new Conditions(next.fatigueLevel(), requiredArea, next.visitAt(),
                        next.transport(), next.availableMinutes(), next.budgetLimitKrw(),
                        next.categories(), next.replaceStep(), next.maxStops(), next.avoidCategory(), next.extraBudgetMinutes());
            }
        }
        Plan basePlan = base;
        List<Plan> options = recommendations.recommend(next, weekend ? null : route.origin(),
                weekend ? null : route.returnTo(), base, requiredPlaceId);
        if (options.isEmpty() && next.extraBudgetMinutes() == null && next.categories() != null && !next.categories().isEmpty()
                && !next.categories().contains(Category.CAFE.name())
                && !next.categories().contains(Category.RESTAURANT.name())) {
            Conditions relaxed = new Conditions(next.fatigueLevel(), next.areaCode(), next.visitAt(),
                    next.transport(), next.availableMinutes(), next.budgetLimitKrw(),
                    List.of(), next.replaceStep(), next.maxStops(), next.avoidCategory(), null);
            options = recommendations.recommend(relaxed, weekend ? null : route.origin(),
                    weekend ? null : route.returnTo(), base, requiredPlaceId);
            if (!options.isEmpty()) {
                next = relaxed;
            }
        }
        if (basePlan != null) {
            var previousStops = basePlan.steps().stream().map(this::visitId).toList();
            List<Plan> changed = options.stream()
                    .filter(option -> !option.steps().stream().map(this::visitId).toList().equals(previousStops))
                    .toList();
            if (!changed.isEmpty() || chat.describesChange(input.text())) {
                options = changed;
            }
        }
        if (options.isEmpty()) {
            if (weekend) {
                updateRequest(requestId, next, Outcome.NO_MATCH);
            }
            String noMatchAnswer = advisor.conversationalReply(
                    input.text(),
                    "현재 DB에서 해당 조건에 딱 맞는 장소를 찾지 못했습니다. 다른 동네나 활동(카페/맛집/전시/산책)을 제안해 주세요.",
                    "조건에 딱 맞는 장소를 찾지 못했어요. 동네나 활동(카페·맛집·전시·산책)을 살짝 바꿔서 말씀해 주시면 바로 찾아올게요!");
            return new MessageResult(requestId, Outcome.NO_MATCH, noMatchAnswer, List.of(), null);
        }
        String fallbackAnswer;
        Plan previewFirst = options.getFirst();
        if (basePlan != null && next.replaceStep() != null
                && next.replaceStep() <= basePlan.steps().size()
                && next.replaceStep() <= previewFirst.steps().size()) {
            String oldName = basePlan.steps().get(next.replaceStep() - 1).name();
            String newName = previewFirst.steps().get(next.replaceStep() - 1).name();
            fallbackAnswer = "요청하신 대로 " + oldName + " 대신 " + newName + "으로 교체해 왔습니다! (총 약 " + previewFirst.totalMinutes() + "분)";
        } else {
            fallbackAnswer = "빳대리가 코스를 짜왔습니다! 추천 코스는 " + previewFirst.summary() + "이며, 예상 소요 시간은 약 " + previewFirst.totalMinutes() + "분이에요.";
        }
        ChatAdvisor.Decision decision = advisor.chooseAndReply(input.text(), options, next, basePlan, fallbackAnswer);
        Plan plan = decision.plan();
        Conditions stored = namedTarget == null ? next : replacement(next, previous.categories(), null, previous.maxStops());
        savePlan(requestId, plan, stored);
        updateRequest(requestId, stored, Outcome.PLAN_READY);
        String answer = decision.reply();
        return new MessageResult(requestId, Outcome.PLAN_READY, answer, List.of(), plan);
    }

    private String visitId(Step step) {
        return step.eventSession() == null ? step.placeId() : step.eventSession().sessionId();
    }

    private String stepCategory(Step step) {
        if (step.eventSession() != null) {
            return step.category();
        }
        Candidate candidate = mapper.candidate(step.placeId());
        return candidate != null && candidate.foodType() != null ? candidate.foodType() : step.category();
    }

    private Conditions replacement(Conditions conditions, List<String> categories, Integer step, Integer maxStops) {
        return new Conditions(conditions.fatigueLevel(), conditions.areaCode(), conditions.visitAt(),
                conditions.transport(), conditions.availableMinutes(), conditions.budgetLimitKrw(), categories, step,
                maxStops, conditions.avoidCategory(), conditions.extraBudgetMinutes());
    }

    @Transactional
    public StateResult confirm(String userId, String id, ConfirmInput input) {
        requireAfterWork(owned(userId, id, true));
        Plan selected = requirePlan(id, input.planId());
        var existing = mapper.confirmation(id);
        boolean alreadyConfirmed = existing != null && existing.planId().equals(input.planId());
        if (state(existing) == State.COMPLETED) {
            if (alreadyConfirmed) {
                return new StateResult(State.COMPLETED, confirmation(existing));
            }
            throw conflict("완료한 코스의 확정 버전은 바꿀 수 없습니다.");
        }
        for (Step step : selected.steps()) {
            if (step.eventSession() != null) {
                var current = events.lock(step.eventSession().sessionId());
                if (current == null || current.status() != Status.ACTIVE
                        || !current.startsAt().equals(utc(step.arriveAt())) || !current.endsAt().equals(utc(step.leaveAt()))) {
                    throw ApiException.conflict("EVENT_SESSION_UNAVAILABLE", "시간이 변경되었거나 이용할 수 없는 회차입니다. 새 코스를 추천받아 주세요.");
                }
            }
        }
        if (alreadyConfirmed) {
            return new StateResult(State.CONFIRMED, confirmation(existing));
        }
        if (!Objects.equals(existing == null ? null : existing.planId(), input.expectedPlanId())) {
            throw ApiException.conflict("PLAN_VERSION_CONFLICT", "현재 확정한 코스가 변경되었습니다.");
        }
        if (existing == null) {
            mapper.insertConfirmation(id, input.planId());
        } else {
            mapper.deleteFeedback(id);
            mapper.changeConfirmation(id, input.planId());
        }
        return new StateResult(State.CONFIRMED, confirmation(mapper.confirmation(id)));
    }

    @Transactional
    public void cancelConfirmation(String userId, String id, String expectedPlanId) {
        owned(userId, id, true);
        ConfirmationRow current = mapper.confirmation(id);
        if (current == null) {
            return;
        }
        if (state(current) == State.COMPLETED) {
            throw conflict("완료한 코스는 초안으로 되돌릴 수 없습니다.");
        }
        if (!current.planId().equals(expectedPlanId)) {
            throw ApiException.conflict("PLAN_VERSION_CONFLICT", "현재 확정한 코스가 변경되었습니다.");
        }
        mapper.deleteFeedback(id);
        mapper.deleteConfirmation(id);
        mapper.registerDraft(id, current.planId());
    }

    @Transactional
    public StateResult complete(String userId, String id, CompleteInput input) {
        requireAfterWork(owned(userId, id, true));
        if (input.planId() == null || input.planId().isBlank()) {
            throw ApiException.invalid("planId가 필요합니다.");
        }
        ConfirmationRow current = mapper.confirmation(id);
        if (current == null || !current.planId().equals(input.planId())) {
            throw ApiException.conflict("PLAN_VERSION_CONFLICT", "현재 확정한 코스로 완료를 요청해 주세요.");
        }
        mapper.complete(id);
        return new StateResult(State.COMPLETED, confirmation(mapper.confirmation(id)));
    }

    @Transactional
    public void cancelCompletion(String userId, String id, OffsetDateTime expectedCompletedAt) {
        owned(userId, id, true);
        ConfirmationRow current = mapper.confirmation(id);
        if (current == null) {
            throw conflict("확정한 일정을 찾을 수 없습니다.");
        }
        if (current.completedAt() == null) {
            return;
        }
        if (!current.completedAt().equals(utc(expectedCompletedAt))) {
            throw conflict("이용 완료 시각이 변경되었습니다. 상세보기를 새로고침한 뒤 다시 시도해 주세요.");
        }
        mapper.cancelCompletion(id);
    }

    @Transactional
    public Feedback createFeedback(String userId, String id, FeedbackInput input) {
        completedRequest(userId, id, true);
        int score = validateScore(input.satisfaction());
        String comment = validateComment(input.comment());
        FeedbackRow existing = mapper.feedback(id);
        if (existing != null) {
            if (existing.satisfaction() == score && Objects.equals(existing.comment(), comment)) {
                return feedback(existing);
            }
            throw ApiException.conflict("FEEDBACK_EXISTS", "이미 제출한 피드백은 수정 API를 사용해 주세요.");
        }
        mapper.insertFeedback(id, score, comment);
        return feedback(mapper.feedback(id));
    }

    @Transactional(readOnly = true)
    public Feedback readFeedback(String userId, String id) {
        completedRequest(userId, id, false);
        return feedback(requireFeedback(id));
    }

    @Transactional
    public Feedback updateFeedback(String userId, String id, JsonNode input) {
        completedRequest(userId, id, true);
        if (!input.isObject() || (!input.has("satisfaction") && !input.has("comment"))) {
            throw ApiException.invalid("satisfaction 또는 comment가 필요합니다.");
        }
        FeedbackRow existing = requireFeedback(id);
        JsonNode scoreNode = input.get("satisfaction");
        JsonNode commentNode = input.get("comment");
        if ((scoreNode != null && (!scoreNode.isIntegralNumber() || !scoreNode.canConvertToInt()))
                || (commentNode != null && !commentNode.isTextual() && !commentNode.isNull())) {
            throw ApiException.invalid("피드백 값의 형식을 확인해 주세요.");
        }
        int score = scoreNode == null ? existing.satisfaction() : validateScore(scoreNode.intValue());
        String comment = commentNode == null ? existing.comment() : validateComment(commentNode.textValue());
        mapper.updateFeedback(id, score, comment);
        return feedback(mapper.feedback(id));
    }

    @Transactional
    public void deleteFeedback(String userId, String id) {
        completedRequest(userId, id, true);
        if (mapper.deleteFeedback(id) == 0) {
            throw missingFeedback();
        }
    }

    private boolean equivalent(Conditions previous, Conditions next) {
        return Objects.equals(previous.areaCode(), next.areaCode()) && Objects.equals(previous.visitAt(), next.visitAt())
                && previous.transport() == next.transport() && Objects.equals(previous.availableMinutes(), next.availableMinutes())
                && Objects.equals(previous.budgetLimitKrw(), next.budgetLimitKrw())
                && Objects.equals(previous.categories(), next.categories()) && Objects.equals(previous.maxStops(), next.maxStops());
    }

    private Conditions afterWork(RequestInput input, Conditions current, RouteInput route) {
        Fatigue fatigue = input.fatigueLevel() != null ? input.fatigueLevel() : current == null ? null : current.fatigueLevel();
        if (fatigue == null) {
            throw ApiException.invalid("fatigueLevel이 필요합니다.");
        }
        int window = input.availableMinutes() != null ? input.availableMinutes() : current == null ? 240 : current.availableMinutes();
        Integer budget = input.budgetLimitKrw() != null ? input.budgetLimitKrw() : current == null ? null : current.budgetLimitKrw();
        if (window < 1 || window > 1440 || (budget != null && (budget < 0 || budget > 100_000_000))) {
            throw ApiException.invalid("가용 시간(1~1440분) 또는 예산 범위를 확인해 주세요.");
        }
        OffsetDateTime visitAt = input.visitAt() != null ? input.visitAt()
                : current == null ? defaultAfterWorkDeparture() : current.visitAt();
        if (visitAt.getYear() < 1000 || visitAt.getYear() > 9998) {
            throw ApiException.invalid("지원하는 방문 날짜 범위를 확인해 주세요.");
        }
        Transport transport = input.transport() != null ? input.transport()
                : current == null ? route.defaultTransport() : current.transport();
        List<String> categories = current == null ? List.of() : current.categories();
        if (input.preferredCategories() != null) {
            if (input.preferredCategories().size() > Category.values().length
                    || input.preferredCategories().stream().anyMatch(Objects::isNull)) {
                throw ApiException.invalid("preferredCategories에 유효한 활동 유형을 입력해 주세요.");
            }
            categories = input.preferredCategories().stream().map(Category::name).distinct().toList();
        }
        Integer maxStops = input.maxStops() != null ? input.maxStops() : current == null ? null : current.maxStops();
        if (maxStops != null && (maxStops < 1 || maxStops > 2)) {
            throw ApiException.invalid("maxStops는 1 또는 2여야 합니다.");
        }
        Integer extra = input.extraBudgetMinutes() != null ? input.extraBudgetMinutes()
                : current == null ? null : current.extraBudgetMinutes();
        if (extra != null) {
            if (!Set.of(30, 60, 90).contains(extra)) {
                throw ApiException.invalid("퇴근길에 더 쓸 시간은 30분, 60분, 90분 중에서 선택해 주세요.");
            }
            if (categories.size() != 1 || !Set.of("CAFE", "OUTDOOR", "RESTAURANT", "FOOD").contains(categories.getFirst())) {
                throw ApiException.invalid("더 쓸 시간으로 추천받으려면 카페, 산책, 식사 중 한 가지를 선택해 주세요.");
            }
            maxStops = 1;
        }
        return new Conditions(fatigue, null, visitAt, transport, window, budget, categories, null, maxStops,
                route.avoidCategory(), extra);
    }

    private OffsetDateTime defaultAfterWorkDeparture() {
        OffsetDateTime now = OffsetDateTime.now(LOCAL_ZONE).withNano(0);
        OffsetDateTime evening = now.toLocalDate().atTime(18, 0).atZone(LOCAL_ZONE).toOffsetDateTime();
        return now.isBefore(evening) ? evening : now;
    }

    private RouteInput route(String userId, Coordinate origin, Coordinate returnTo, boolean requireReturn) {
        var commute = commutes.find(userId);
        boolean useSavedOrigin = origin == null && commute != null;
        Coordinate resolvedOrigin = useSavedOrigin ? coordinate(commute.workStation()) : origin;
        Coordinate resolvedReturn = returnTo == null && commute != null && (useSavedOrigin || requireReturn)
                ? coordinate(commute.homeStation()) : returnTo;
        if (resolvedOrigin == null) {
            throw ApiException.invalid("origin 좌표를 입력하거나 출퇴근 동선을 저장해 주세요.");
        }
        requireCoordinate(resolvedOrigin, "origin");
        if (requireReturn) {
            requireCoordinate(resolvedReturn, "returnTo");
        } else {
            optionalCoordinate(resolvedReturn, "returnTo");
        }
        return new RouteInput(resolvedOrigin, resolvedReturn, useSavedOrigin ? commute.transport() : Transport.WALK,
                commute == null ? null : commute.avoidCategory());
    }

    private Coordinate coordinate(Station station) {
        return new Coordinate(station.latitude(), station.longitude());
    }

    private record RouteInput(Coordinate origin, Coordinate returnTo, Transport defaultTransport, Category avoidCategory) {}

    private void requireCoordinate(Coordinate point, String field) {
        if (point == null) {
            throw ApiException.invalid(field + " 좌표가 필요합니다.");
        }
        optionalCoordinate(point, field);
    }

    private void optionalCoordinate(Coordinate point, String field) {
        if (point != null && (point.latitude() == null || point.longitude() == null
                || !Double.isFinite(point.latitude()) || !Double.isFinite(point.longitude())
                || Math.abs(point.latitude()) > 90 || Math.abs(point.longitude()) > 180)) {
            throw ApiException.invalid(field + " 좌표 범위를 확인해 주세요.");
        }
    }

    private <T> T idempotent(String user, String operation, String key, Object input, Class<T> type, Supplier<T> action) {
        if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw ApiException.invalid("Idempotency-Key는 공백 없이 1~100자의 ASCII 문자여야 합니다.");
        }
        if (operation.length() > 100) {
            throw ApiException.missing("REQUEST_NOT_FOUND", "추천 요청을 찾을 수 없습니다.");
        }
        if (accounts.lockAccount(user) == null) {
            throw ApiException.unauthorized("로그인이 필요합니다.");
        }
        String fingerprint = jwt.fingerprint(encode(input));
        IdempotencyRow existing = mapper.idempotency(user, operation, key);
        if (existing != null) {
            if (!existing.fingerprint().equals(fingerprint)) {
                throw ApiException.conflict("IDEMPOTENCY_CONFLICT", "같은 키에 다른 요청을 사용할 수 없습니다.");
            }
            return decode(existing.responseJson(), type);
        }
        T result = action.get();
        mapper.saveIdempotency(user, operation, key, fingerprint, encode(result));
        return result;
    }

    private RequestRow owned(String userId, String id, boolean lock) {
        RequestRow row = lock ? mapper.lock(userId, id) : mapper.find(userId, id);
        if (row == null) {
            throw ApiException.missing("REQUEST_NOT_FOUND", "추천 요청을 찾을 수 없습니다.");
        }
        return row;
    }

    private void requireAfterWork(RequestRow row) {
        if (row.contextType() != Context.AFTER_WORK) {
            throw conflict("주말 추천은 채팅 추천까지 지원합니다.");
        }
    }

    private void completedRequest(String user, String id, boolean lock) {
        requireAfterWork(owned(user, id, lock));
        if (state(mapper.confirmation(id)) != State.COMPLETED) {
            throw conflict("완료한 코스에 피드백을 남길 수 있습니다.");
        }
    }

    private Plan requirePlan(String requestId, String planId) {
        if (planId == null || planId.isBlank()) {
            throw ApiException.invalid("추천 버전의 planId가 필요합니다.");
        }
        Plan plan = assemble(mapper.findPlan(requestId, planId));
        if (plan == null) {
            throw ApiException.missing("PLAN_NOT_FOUND", "추천 버전을 찾을 수 없습니다.");
        }
        return plan;
    }

    private FeedbackRow requireFeedback(String id) {
        FeedbackRow result = mapper.feedback(id);
        if (result == null) {
            throw missingFeedback();
        }
        return result;
    }

    private ApiException missingFeedback() {
        return ApiException.missing("FEEDBACK_NOT_FOUND", "등록된 피드백을 찾을 수 없습니다.");
    }

    private int validateScore(Integer score) {
        if (score == null || score < 1 || score > 5) {
            throw ApiException.invalid("satisfaction은 1~5 사이의 정수여야 합니다.");
        }
        return score;
    }

    private String validateComment(String comment) {
        if (comment != null && comment.length() > 1000) {
            throw ApiException.invalid("comment를 1000자 이하로 입력해 주세요.");
        }
        return comment;
    }

    private void updateRequest(String id, Conditions value, Outcome outcome) {
        mapper.updateRequest(id, value, utc(value.visitAt()), encode(value), outcome);
    }

    private void savePlan(String id, Plan plan, Conditions conditions) {
        if (plan == null) {
            return;
        }
        mapper.insertPlan(id, plan, encode(conditions), utc(plan.estimatedHomeAt()));
        for (Step step : plan.steps()) {
            boolean fixed = step.eventSession() != null;
            mapper.insertStep(plan.planId(), step, utc(step.arriveAt()), utc(step.leaveAt()),
                    fixed ? step.eventSession().sessionId() : null, fixed ? step.name() : null);
        }
    }

    private Plan assemble(PlanRow row) {
        if (row == null) {
            return null;
        }
        List<Step> steps = mapper.steps(row.planId()).stream().map(this::assembleStep).toList();
        return new Plan(row.planId(), row.parentPlanId(), row.summary(), row.totalMinutes(), row.extraTravelMinutes(),
                row.returnTravelMinutes(), outputTime(row.estimatedHomeAt()), row.estimatedCostKrw(), steps, row.extraBudgetMinutes());
    }

    private Step assembleStep(StepRow step) {
        var start = outputTime(step.arriveAt());
        var end = outputTime(step.leaveAt());
        SessionInfo info = null;
        String category = step.category();
        if (step.eventSessionId() != null) {
            var current = events.find(step.eventSessionId());
            var status = current.status();
            if (status == Status.ACTIVE && !current.endsAt().equals(step.leaveAt())) {
                status = Status.STALE;
            }
            info = new SessionInfo(current.sessionId(), current.kind(), start, end, current.bookingUrl(), status, current.bookingLinks());
            category = current.kind().name();
        }
        return new Step(step.stepNo(), step.placeId(), step.name(), category, step.latitude(), step.longitude(),
                start, end, step.travelMinutesFromPrevious(), step.recommendationReason(), info, step.imageUrl());
    }

    private Conditions conditions(RequestRow row) { return decode(row.conditionsJson(), Conditions.class); }
    private Plan first(List<Plan> plans) { return plans.isEmpty() ? null : plans.getFirst(); }
    private Outcome outcome(Plan plan) { return plan == null ? Outcome.NO_MATCH : Outcome.PLAN_READY; }
    private State state(ConfirmationRow row) {
        return row == null ? State.DRAFT : row.completedAt() == null ? State.CONFIRMED : State.COMPLETED;
    }

    private Confirmation confirmation(ConfirmationRow row) {
        return row == null ? null : new Confirmation(row.planId(), outputTime(row.confirmedAt()), outputTime(row.completedAt()));
    }

    private Feedback feedback(FeedbackRow row) {
        return row == null ? null : new Feedback(row.satisfaction(), row.comment(), outputTime(row.submittedAt()));
    }

    private OffsetDateTime outputTime(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC).atZoneSameInstant(LOCAL_ZONE).toOffsetDateTime();
    }

    private LocalDateTime utc(OffsetDateTime value) {
        return value == null ? null : value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private ApiException conflict(String message) { return ApiException.conflict("INVALID_PLAN_STATE", message); }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize planning data", error);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not read planning data", error);
        }
    }
}
