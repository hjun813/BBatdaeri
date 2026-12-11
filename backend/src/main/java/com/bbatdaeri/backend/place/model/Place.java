package com.bbatdaeri.backend.place.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record Place(
        String placeId,
        String name,
        String category,
        BigDecimal latitude,
        BigDecimal longitude,
        LocalDateTime verifiedAt
) {
}
