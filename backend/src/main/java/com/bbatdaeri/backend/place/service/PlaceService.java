package com.bbatdaeri.backend.place.service;

import com.bbatdaeri.backend.place.dto.PlaceDetailResponse;
import com.bbatdaeri.backend.place.dto.PlaceRegionResponse;
import com.bbatdaeri.backend.place.dto.PlaceSummaryResponse;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.place.model.Place;
import com.bbatdaeri.backend.tour.TourRegionResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PlaceService {

    private final PlaceMapper placeMapper;
    private final ObjectProvider<TourRegionResolver> regionResolver;

    public PlaceService(PlaceMapper placeMapper, ObjectProvider<TourRegionResolver> regionResolver) {
        this.placeMapper = placeMapper;
        this.regionResolver = regionResolver;
    }

    @Transactional(readOnly = true)
    public List<PlaceSummaryResponse> search(String category, String areaCode, String areaPrefix,
                                             String query, Double lat, Double lng, int limit) {
        int capped = Math.max(1, Math.min(limit, 80));
        String cleanCategory = blankToNull(category);
        String cleanArea = blankToNull(areaCode);
        String cleanPrefix = blankToNull(areaPrefix);
        String cleanQuery = blankToNull(query);
        if (cleanArea == null && cleanQuery != null) {
            TourRegionResolver resolver = regionResolver.getIfAvailable();
            if (resolver != null) {
                String resolved = resolver.resolve(cleanQuery, null);
                if (resolved != null) {
                    cleanArea = resolved;
                    cleanPrefix = null;
                    cleanQuery = null;
                }
            }
        }
        return placeMapper.searchPlaces(cleanCategory, cleanArea, cleanPrefix, cleanQuery, lat, lng, capped);
    }

    @Transactional(readOnly = true)
    public PlaceRegionResponse resolveRegion(double lat, double lng) {
        if (!Double.isFinite(lat) || !Double.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
            return null;
        }
        PlaceMapper.RegionRow row = placeMapper.findNearestRegion(lat, lng);
        if (row == null || row.areaCode() == null || row.areaCode().isBlank()) {
            return null;
        }
        String code = row.areaCode();
        String prefix = areaPrefix(code);
        String province = row.provinceName();
        String district = row.districtName();
        if (province == null && (code.startsWith("SEOUL_") || code.startsWith("KR_11"))) {
            province = "서울특별시";
        }
        if (district == null && "SEOUL_SEONGDONG".equals(code)) {
            district = "성동구";
        }
        return new PlaceRegionResponse(code, prefix, province, district);
    }

    private String areaPrefix(String areaCode) {
        if (areaCode.startsWith("SEOUL_")) {
            return "KR_11";
        }
        if (areaCode.matches("KR_[0-9]{5}")) {
            return areaCode.substring(0, 5);
        }
        return areaCode;
    }

    private String blankToNull(String value) {
        if (value == null) return null;
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    @Transactional(readOnly = true)
    public PlaceDetailResponse getDetail(String placeId) {
        Place place = placeMapper.findActivePlace(placeId).orElseThrow(PlaceNotFoundException::new);
        return PlaceDetailResponse.from(place, placeMapper.findHours(placeId));
    }
}
