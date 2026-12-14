package com.bbatdaeri.backend.plan.service;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.HistoryDtos.*;
import com.bbatdaeri.backend.plan.dto.PlanDtos.Feedback;
import com.bbatdaeri.backend.plan.mapper.PlanHistoryMapper;
import com.bbatdaeri.backend.plan.mapper.PlanMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

import static com.bbatdaeri.backend.plan.service.RecommendationService.LOCAL_ZONE;

@Service
public class PlanHistoryService {
    private final PlanHistoryMapper history;
    private final PlanMapper plans;

    public PlanHistoryService(PlanHistoryMapper history, PlanMapper plans) {
        this.history = history;
        this.plans = plans;
    }

    @Transactional(readOnly = true)
    public VersionPage versions(String userId, String requestId, String cursor, int limit) {
        requireOwner(userId, requestId);
        validateLimit(limit);
        if (cursor != null && plans.findPlan(requestId, cursor) == null) {
            throw ApiException.missing("PLAN_NOT_FOUND", "추천 버전을 찾을 수 없습니다.");
        }
        var rows = history.versions(requestId, cursor, limit + 1);
        var items = rows.stream().limit(limit).map(row -> new VersionItem(row.planId(),
                row.parentPlanId(), row.summary(), seoul(row.createdAt()), row.confirmed())).toList();
        return new VersionPage(items, rows.size() > limit ? items.getLast().planId() : null);
    }

    @Transactional(readOnly = true)
    public ChatPage messages(String userId, String requestId, long cursor, int limit) {
        requireOwner(userId, requestId);
        validateLimit(limit);
        if (cursor < 0) {
            throw ApiException.invalid("cursor는 0 이상이어야 합니다.");
        }
        var rows = history.messages(requestId, cursor, limit + 1);
        var items = rows.stream().limit(limit).map(row -> new ChatEntry(row.messageId(), row.role(), row.text(),
                row.outcome(), row.planId(), seoul(row.createdAt()))).toList();
        return new ChatPage(items, rows.size() > limit ? items.getLast().messageId() : null);
    }

    public List<ChatSummary> chats(String userId, int limit) {
        validateLimit(limit);
        return history.chats(userId, limit).stream().map(row -> new ChatSummary(row.requestId(),
                row.contextType(), row.text(), seoul(row.updatedAt()))).toList();
    }

    @Transactional(readOnly = true)
    public CalendarMonth month(String userId, String value) {
        YearMonth month = parseMonth(value);
        var items = history.month(userId, monthStartUtc(month), monthStartUtc(month.plusMonths(1))).stream().map(row -> {
            OffsetDateTime completed = seoul(row.completedAt());
            Feedback feedback = row.satisfaction() == null ? null
                    : new Feedback(row.satisfaction(), row.comment(), seoul(row.submittedAt()));
            return new CalendarEntry(row.requestId(), row.planId(), row.summary(), completed.toLocalDate(),
                    completed, feedback);
        }).toList();
        return new CalendarMonth(month.toString(), items);
    }

    private void requireOwner(String userId, String id) {
        if (plans.find(userId, id) == null) {
            throw ApiException.missing("REQUEST_NOT_FOUND", "추천 요청을 찾을 수 없습니다.");
        }
    }

    private void validateLimit(int limit) {
        if (limit < 1 || limit > 100) {
            throw ApiException.invalid("limit은 1~100이어야 합니다.");
        }
    }

    private YearMonth parseMonth(String value) {
        try {
            YearMonth month = YearMonth.parse(value);
            if (month.getYear() >= 1001 && month.getYear() <= 9998) {
                return month;
            }
        } catch (DateTimeParseException ignored) {
            // All unsupported month values share the same API error.
        }
        throw ApiException.invalid("month는 YYYY-MM 형식이어야 합니다.");
    }

    private LocalDateTime monthStartUtc(YearMonth month) {
        return month.atDay(1).atStartOfDay(LOCAL_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private OffsetDateTime seoul(LocalDateTime utc) {
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(LOCAL_ZONE).toOffsetDateTime();
    }
}
