package com.bbatdaeri.backend.place.dto;

public record PlaceRegionResponse(
        String areaCode,
        String areaPrefix,
        String provinceName,
        String districtName
) {
}
