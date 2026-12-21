package com.bbatdaeri.backend.tour;

import java.util.Arrays;

enum PlaceType {
    RESTAURANT(39, "FOOD", 45),
    ATTRACTION(12, "ATTRACTION", 45),
    CULTURE(14, "CULTURE", 60),
    SHOPPING(38, "SHOPPING", 60);

    private final int contentTypeId;
    private final String category;
    private final int typicalStayMinutes;

    PlaceType(int contentTypeId, String category, int typicalStayMinutes) {
        this.contentTypeId = contentTypeId;
        this.category = category;
        this.typicalStayMinutes = typicalStayMinutes;
    }

    static PlaceType fromId(String id) {
        return Arrays.stream(values()).filter(type -> Integer.toString(type.contentTypeId).equals(id.strip()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("수집 분류는 39(음식점), 12(관광지), 14(문화시설), 38(쇼핑) 중에서 선택하세요."));
    }

    int contentTypeId() { return contentTypeId; }
    String category() { return category; }
    int typicalStayMinutes() { return typicalStayMinutes; }
}
