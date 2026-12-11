package com.bbatdaeri.backend.place.model;

import java.time.LocalDate;

public record PlaceHours(
        Integer weekday,
        LocalDate serviceDate,
        Integer startMinute,
        Integer endMinute,
        Integer lastEntryMinute,
        boolean closed
) {
}
