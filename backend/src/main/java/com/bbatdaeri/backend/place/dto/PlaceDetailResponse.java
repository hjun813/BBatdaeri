package com.bbatdaeri.backend.place.dto;

import com.bbatdaeri.backend.place.model.Place;
import com.bbatdaeri.backend.place.model.PlaceHours;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

public record PlaceDetailResponse(
        String placeId,
        String name,
        String category,
        BigDecimal latitude,
        BigDecimal longitude,
        List<OpeningHours> hours,
        OffsetDateTime verifiedAt
) {

    public static PlaceDetailResponse from(Place place, List<PlaceHours> hours) {
        OffsetDateTime verifiedAt = place.verifiedAt() == null ? null : place.verifiedAt().atOffset(ZoneOffset.UTC);
        return new PlaceDetailResponse(place.placeId(), place.name(), place.category(), place.latitude(),
                place.longitude(), hours.stream().map(OpeningHours::from).toList(), verifiedAt);
    }

    public record OpeningHours(
            Integer weekday,
            LocalDate serviceDate,
            Integer startMinute,
            Integer endMinute,
            Integer lastEntryMinute,
            boolean closed
    ) {

        private static OpeningHours from(PlaceHours hours) {
            return new OpeningHours(hours.weekday(), hours.serviceDate(), hours.startMinute(), hours.endMinute(),
                    hours.lastEntryMinute(), hours.closed());
        }
    }
}
