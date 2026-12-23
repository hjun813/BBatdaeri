package com.bbatdaeri.backend.place.dto;

import java.math.BigDecimal;

public record PlaceSummaryResponse(
        String placeId,
        String name,
        String category,
        String foodType,
        String areaCode,
        BigDecimal latitude,
        BigDecimal longitude,
        int expectedStayMin,
        String imageUrl,
        String provinceName,
        String districtName
) {
    public PlaceSummaryResponse(
            String placeId,
            String name,
            String category,
            String foodType,
            String areaCode,
            BigDecimal latitude,
            BigDecimal longitude,
            int expectedStayMin,
            String imageUrl
    ) {
        this(placeId, name, category, foodType, areaCode, latitude, longitude, expectedStayMin, imageUrl, null, null);
    }
}
