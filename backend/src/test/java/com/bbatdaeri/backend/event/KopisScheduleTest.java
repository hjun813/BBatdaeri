package com.bbatdaeri.backend.event;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KopisScheduleTest {
    @Test
    void expandsUnambiguousDayRangesAndSkipsSchedulesWithExceptions() {
        var times = KopisSchedule.parse("화요일 ~ 금요일(20:00), 토요일(16:00,19:00), 일요일(15:00,18:00)");
        assertFalse(times.containsKey(DayOfWeek.MONDAY));
        assertEquals(List.of(LocalTime.of(20, 0)), List.copyOf(times.get(DayOfWeek.TUESDAY)));
        assertEquals(List.of(LocalTime.of(16, 0), LocalTime.of(19, 0)), List.copyOf(times.get(DayOfWeek.SATURDAY)));
        assertTrue(KopisSchedule.parse("토요일(16:00), 공휴일 제외").isEmpty());
        assertEquals(90, KopisSchedule.minutes("1 시간 30 분"));
    }
}
