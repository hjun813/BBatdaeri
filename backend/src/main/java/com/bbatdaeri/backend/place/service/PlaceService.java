package com.bbatdaeri.backend.place.service;

import com.bbatdaeri.backend.place.dto.PlaceDetailResponse;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.place.model.Place;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlaceService {

    private final PlaceMapper placeMapper;

    public PlaceService(PlaceMapper placeMapper) {
        this.placeMapper = placeMapper;
    }

    @Transactional(readOnly = true)
    public PlaceDetailResponse getDetail(String placeId) {
        Place place = placeMapper.findActivePlace(placeId).orElseThrow(PlaceNotFoundException::new);
        return PlaceDetailResponse.from(place, placeMapper.findHours(placeId));
    }
}
