package com.bbatdaeri.backend.tour;

import java.math.BigDecimal;
import java.time.LocalDateTime;

record TourPlace(String placeId, String externalId, String name, String category, String areaCode, BigDecimal latitude,
                 BigDecimal longitude, int stayMinutes, LocalDateTime updatedAt, String foodType, String imageUrl) {
}
