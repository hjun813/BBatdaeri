package com.bbatdaeri.backend.tour;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.regex.Pattern;

@Service
class TourPlaceImport {
    private static final int PAGE_SIZE = 1000;
    private static final DateTimeFormatter MODIFIED = DateTimeFormatter.ofPattern("uuuuMMddHHmmss");
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final Pattern MEDICAL_NAME = Pattern.compile(
            "(병원|의원|보건소|보건지소|치과|성형외과|피부과|약국)([\\p{P}\\s]|$)");
    private final TourApiClient api;
    private final TourPlaceMapper places;
    private final TourRegionMapper regions;

    TourPlaceImport(TourApiClient api, TourPlaceMapper places, TourRegionMapper regions) {
        this.api = api;
        this.places = places;
        this.regions = regions;
    }

    Result collect(Set<PlaceType> types, TourRegion scope) {
        api.requireKey();
        if (scope.district() == null) {
            importRegionNames(scope.province());
        }
        int processed = 0;
        int skipped = 0;
        for (PlaceType type : types) {
            int pageNumber = 1;
            long rowsRead = 0;
            TourApiClient.Page page;
            do {
                page = api.places(type, scope, pageNumber, PAGE_SIZE);
                if (page.items().isEmpty() && rowsRead < page.totalCount()) {
                    throw new IllegalStateException("TourAPI 페이지에 예정된 항목이 없습니다. contentTypeId="
                            + type.contentTypeId() + " · page=" + pageNumber);
                }
                pageNumber++;
                // TourAPI can report only the remaining rows in numOfRows on the last page.
                rowsRead += page.items().size();
                var batch = new LinkedHashMap<String, TourPlace>();
                for (JsonNode item : page.items()) {
                    TourPlace place = toPlace(item, type, scope);
                    if (place == null) {
                        skipped++;
                    } else {
                        batch.put(place.externalId(), place);
                    }
                }
                if (!batch.isEmpty()) {
                    places.upsertPage(batch.values().stream().toList());
                    processed += batch.size();
                }
            } while (rowsRead < page.totalCount());
        }
        return new Result(processed, skipped);
    }

    private TourPlace toPlace(JsonNode item, PlaceType type, TourRegion scope) {
        String id = item.path("contentid").asText().strip();
        String name = HtmlUtils.htmlUnescape(item.path("title").asText()).strip();
        if (!id.matches("[0-9]{1,30}") || name.isBlank() || name.codePointCount(0, name.length()) > 160
                || item.path("contenttypeid").asInt(-1) != type.contentTypeId()
                || (type == PlaceType.SHOPPING && MEDICAL_NAME.matcher(name).find())) {
            return null;
        }
        String province = item.path("lDongRegnCd").asText().strip();
        String district = item.path("lDongSignguCd").asText().strip();
        String area = TourRegion.areaCode(province, district);
        if (!scope.accepts(province, district)) {
            String address = item.path("addr1").asText().strip();
            if ("11200".equals(scope.label()) && (province.isEmpty() || province.equals("11"))
                    && (district.isEmpty() || district.equals("200") || district.equals("11200"))
                    && address.matches("서울(?:특별시)?\\s+성동구(?:\\s+.*)?")) {
                area = "SEOUL_SEONGDONG";
            } else {
                return null;
            }
        }
        try {
            BigDecimal latitude = coordinate(item, "mapy", "32", "39");
            BigDecimal longitude = coordinate(item, "mapx", "124", "132");
            return new TourPlace("tourapi-" + id, id, name, type.category(), area, latitude, longitude,
                    type.typicalStayMinutes(), modifiedAt(item.path("modifiedtime").asText()),
                    type == PlaceType.RESTAURANT ? foodType(item) : null, imageUrl(item));
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private String imageUrl(JsonNode item) {
        String raw = item.path("firstimage").asText("").strip();
        if (raw.isEmpty()) {
            raw = item.path("firstimage2").asText("").strip();
        }
        if (raw.isEmpty() || raw.length() > 1024) {
            return null;
        }
        if (raw.startsWith("http://tong.visitkorea.or.kr/")) {
            raw = "https://" + raw.substring("http://".length());
        }
        return raw.startsWith("https://") || raw.startsWith("http://") ? raw : null;
    }

    private String foodType(JsonNode item) {
        String code = item.path("lclsSystm3").asText();
        if (code.startsWith("FD05") || "FD030100".equals(code)) {
            return "CAFE";
        }
        if (code.startsWith("FD01") || code.startsWith("FD02") || "FD030200".equals(code) || "FD030400".equals(code)) {
            return "RESTAURANT";
        }
        String legacy = item.path("cat3").asText();
        if ("A05020900".equals(legacy)) {
            return "CAFE";
        }
        return legacy.matches("A05020[1-7]00") ? "RESTAURANT" : null;
    }

    private void importRegionNames(String scopeProvince) {
        var entries = new LinkedHashMap<String, TourRegionMapper.Region>();
        for (JsonNode province : api.regionCodes(null)) {
            String code = province.path("code").asText().strip();
            String provinceName = province.path("name").asText().strip();
            if ((!code.matches("[0-9]{2}") && !TourRegion.SEJONG.equals(code)) || provinceName.isEmpty()
                    || (scopeProvince != null && !scopeProvince.equals(code))) {
                continue;
            }
            if (TourRegion.SEJONG.equals(code)) {
                String area = TourRegion.areaCode(code, "");
                entries.put(area, new TourRegionMapper.Region(area, provinceName, provinceName));
                continue;
            }
            for (JsonNode district : api.regionCodes(code)) {
                String area = TourRegion.areaCode(code, district.path("code").asText().strip());
                String districtName = district.path("name").asText().strip();
                if (area != null && !districtName.isEmpty()) {
                    entries.put(area, new TourRegionMapper.Region(area, provinceName, districtName));
                }
            }
        }
        if (entries.isEmpty()) {
            throw new IllegalStateException("TourAPI에서 사용할 수 있는 시군구 목록을 가져오지 못했습니다.");
        }
        regions.upsert(entries.values().stream().toList());
    }

    private BigDecimal coordinate(JsonNode item, String field, String min, String max) {
        String text = item.path(field).asText().strip();
        if (!text.matches("[0-9]{1,3}(?:\\.[0-9]{1,18})?")) {
            throw new IllegalArgumentException("Invalid coordinate");
        }
        BigDecimal value = new BigDecimal(text);
        if (value.compareTo(new BigDecimal(min)) < 0 || value.compareTo(new BigDecimal(max)) > 0) {
            throw new IllegalArgumentException("Coordinate outside the service area");
        }
        return value.setScale(6, java.math.RoundingMode.HALF_UP);
    }

    private LocalDateTime modifiedAt(String text) {
        try {
            return LocalDateTime.parse(text, MODIFIED).atZone(KOREA)
                    .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException error) {
            return null;
        }
    }

    record Result(int processed, int skipped) {}
}
