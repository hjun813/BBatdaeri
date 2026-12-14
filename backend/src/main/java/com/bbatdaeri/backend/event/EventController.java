package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.event.EventData.Kind;
import com.bbatdaeri.backend.event.EventData.SessionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

import static com.bbatdaeri.backend.event.EventData.SEOUL;
import static com.bbatdaeri.backend.event.EventData.utc;

@RestController
@RequestMapping("/api/v1/event-sessions")
@Tag(name = "영화·공연 회차")
@SecurityRequirement(name = "bearerAuth")
public class EventController {
    private final EventMapper events;

    public EventController(EventMapper events) {
        this.events = events;
    }

    @GetMapping
    @Operation(summary = "지정한 날짜의 추천 가능한 영화·공연 회차 조회", description = "날짜는 한국 시간 기준입니다.")
    public List<SessionView> list(@RequestParam LocalDate date,
                                  @Parameter(example = "SEOUL_SEONGDONG") @RequestParam(required = false) String areaCode,
                                  @RequestParam(required = false) Kind kind) {
        if (date.getYear() < 1001 || date.getYear() > 9998) {
            throw ApiException.invalid("조회할 날짜를 확인해 주세요.");
        }
        return events.available(utc(date.atStartOfDay(SEOUL).toOffsetDateTime()),
                        utc(date.plusDays(1).atStartOfDay(SEOUL).toOffsetDateTime()), areaCode, kind, null, null, 0, 0, 100)
                .stream().map(row -> new SessionView(row.title(), row.placeId(), row.venueName(), row.areaCode(),
                        row.latitude(), row.longitude(), row.info())).toList();
    }
}
