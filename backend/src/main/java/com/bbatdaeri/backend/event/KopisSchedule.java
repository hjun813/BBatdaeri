package com.bbatdaeri.backend.event;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.*;
import java.util.regex.Pattern;

final class KopisSchedule {
    private static final String WEEK = "월화수목금토일";
    private static final String CLOCK = "(?:[01]?\\d|2[0-3]):[0-5]\\d";
    private static final Pattern RULE = Pattern.compile(
            "(매일|[" + WEEK + "]요일(?:~[" + WEEK + "]요일)?)\\((" + CLOCK + "(?:," + CLOCK + ")*)\\)");
    private static final Pattern RUNTIME = Pattern.compile("(?:(\\d{1,2})시간)?(?:(\\d{1,3})분)?");

    private KopisSchedule() {}

    static Map<DayOfWeek, SortedSet<LocalTime>> parse(String value) {
        String input = value.replaceAll("\\s+", "");
        Map<DayOfWeek, SortedSet<LocalTime>> times = new EnumMap<>(DayOfWeek.class);
        var rule = RULE.matcher(input);
        int end = 0;
        while (rule.find()) {
            if (!input.substring(end, rule.start()).equals(end == 0 ? "" : ",")) {
                return Map.of();
            }
            String days = rule.group(1);
            int first = days.equals("매일") ? 1 : WEEK.indexOf(days.charAt(0)) + 1;
            int last = days.equals("매일") ? 7 : WEEK.indexOf(days.charAt(days.length() - 3)) + 1;
            if (first > last) {
                return Map.of();
            }
            for (int day = first; day <= last; day++) {
                var slots = times.computeIfAbsent(DayOfWeek.of(day), ignored -> new TreeSet<>());
                for (String clock : rule.group(2).split(",")) {
                    slots.add(LocalTime.parse(clock.length() == 4 ? "0" + clock : clock));
                }
            }
            end = rule.end();
        }
        return end == input.length() ? times : Map.of();
    }

    static int minutes(String value) {
        var duration = RUNTIME.matcher(value.replaceAll("\\s+", ""));
        if (!duration.matches()) {
            return 0;
        }
        int hours = duration.group(1) == null ? 0 : Integer.parseInt(duration.group(1));
        int minutes = duration.group(2) == null ? 0 : Integer.parseInt(duration.group(2));
        return hours * 60 + minutes;
    }
}
