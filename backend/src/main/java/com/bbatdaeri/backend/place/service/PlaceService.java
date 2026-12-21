package com.bbatdaeri.backend.place.service;

import com.bbatdaeri.backend.place.dto.PlaceDetailResponse;
import com.bbatdaeri.backend.place.dto.PlaceSummaryResponse;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.place.model.Place;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PlaceService {

    private final PlaceMapper placeMapper;

    public PlaceService(PlaceMapper placeMapper) {
        this.placeMapper = placeMapper;
    }

    @Transactional(readOnly = true)
    public List<PlaceSummaryResponse> search(String category, String areaCode, String query, int limit) {
        int capped = Math.max(1, Math.min(limit, 80));
        String cleanCategory = category == null ? null : category.strip();
        String cleanArea = areaCode == null ? null : areaCode.strip();
        String cleanQuery = query == null ? null : query.strip();
        return placeMapper.searchPlaces(cleanCategory, cleanArea, cleanQuery, capped);
    }

    @Transactional(readOnly = true)
    public PlaceDetailResponse getDetail(String placeId) {
        Place place = placeMapper.findActivePlace(placeId).orElseThrow(PlaceNotFoundException::new);
        return PlaceDetailResponse.from(place, placeMapper.findHours(placeId));
    }
}
