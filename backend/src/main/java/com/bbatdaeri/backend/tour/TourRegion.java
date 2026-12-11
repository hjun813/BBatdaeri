package com.bbatdaeri.backend.tour;

record TourRegion(String province, String district) {
    static final String SEJONG = "36110";
    static TourRegion parse(String value) {
        String code = value.strip();
        if ("ALL".equalsIgnoreCase(code)) {
            return new TourRegion(null, null);
        }
        if ("36".equals(code) || SEJONG.equals(code)) {
            return new TourRegion(SEJONG, null);
        }
        if (!code.matches("[0-9]{2}(?:[0-9]{3})?")) {
            throw new IllegalArgumentException("BBATDAERI_TOUR_REGION은 ALL, 시도 2자리 또는 시군구 5자리 코드여야 합니다.");
        }
        return new TourRegion(code.substring(0, 2), code.length() == 5 ? code.substring(2) : null);
    }

    static String areaCode(String province, String district) {
        // The provider uses the five-digit Sejong code in both fields.
        if (SEJONG.equals(province) && (SEJONG.equals(district) || district.isEmpty())) {
            return "KR_" + SEJONG;
        }
        if (!province.matches("[0-9]{2}")) {
            return null;
        }
        if (district.matches(province + "[0-9]{3}")) {
            district = district.substring(2);
        }
        if (!district.matches("[0-9]{3}")) {
            return null;
        }
        return "11200".equals(province + district) ? "SEOUL_SEONGDONG" : "KR_" + province + district;
    }

    boolean accepts(String actualProvince, String actualDistrict) {
        if (province == null) {
            return true;
        }
        if (!province.equals(actualProvince)) {
            return false;
        }
        return district == null || district.equals(actualDistrict) || (province + district).equals(actualDistrict);
    }

    String label() {
        return province == null ? "전국" : province + (district == null ? "" : district);
    }
}
