package com.bbatdaeri.backend.commute;

import com.bbatdaeri.backend.auth.mapper.AuthMapper;
import com.bbatdaeri.backend.commute.CommuteDtos.Commute;
import com.bbatdaeri.backend.commute.CommuteDtos.CommuteInput;
import com.bbatdaeri.backend.commute.CommuteDtos.Station;
import com.bbatdaeri.backend.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import com.bbatdaeri.backend.commute.CommuteDtos.PlaceProfile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class CommuteService {
    private final CommuteMapper mapper;
    private final AuthMapper accounts;
    private final ObjectMapper json;

    public CommuteService(CommuteMapper mapper, AuthMapper accounts, ObjectMapper json) {
        this.json = json;
        this.mapper = mapper;
        this.accounts = accounts;
    }

    public List<Station> search(String query, int limit) {
        String term = query.strip();
        if (term.isEmpty() || term.length() > 80 || limit < 1 || limit > 50) {
            throw ApiException.invalid("역 검색어는 1~80자, 조회 건수는 1~50개여야 합니다.");
        }
        if (term.length() > 1 && term.endsWith("역")) {
            term = term.substring(0, term.length() - 1).stripTrailing();
        }
        return mapper.search(term, limit);
    }

    @Transactional(readOnly = true)
    public Commute find(String userId) {
        var place = mapper.place(userId);
        if (place != null && place.active()) return decode(place).asCommute();
        return stations(userId);
    }

    public Commute stations(String userId) {
        var row = mapper.find(userId);
        return row == null ? null : new Commute(mapper.station(row.workStationId()), mapper.station(row.homeStationId()),
                row.transport(), row.avoidCategory());
    }

    public Commute get(String userId) {
        Commute commute = find(userId);
        if (commute == null) {
            throw ApiException.missing("COMMUTE_NOT_FOUND", "저장된 출퇴근 동선이 없습니다.");
        }
        return commute;
    }

    @Transactional
    public Commute save(String userId, CommuteInput input) {
        if (input.transport() == null) {
            throw ApiException.invalid("이동수단을 선택해 주세요.");
        }
        if (accounts.lockAccount(userId) == null) {
            throw ApiException.unauthorized("로그인이 필요합니다.");
        }
        Station work = station(input.workStationId(), "workStationId");
        Station home = station(input.homeStationId(), "homeStationId");
        mapper.deactivatePlace(userId);
        mapper.save(userId, new CommuteMapper.CommuteRow(work.stationId(), home.stationId(),
                input.transport(), input.avoidCategory()));
        return new Commute(work, home, input.transport(), input.avoidCategory());
    }

    private Station station(String id, String field) {
        if (id == null || !id.matches("[A-Z0-9_-]{1,64}")) {
            throw ApiException.invalid(field + "에 역 검색에서 받은 ID를 넣어 주세요.");
        }
        Station station = mapper.station(id);
        if (station == null) {
            throw ApiException.missing("STATION_NOT_FOUND", "선택한 역을 찾을 수 없습니다.");
        }
        return station;
    }

    private PlaceProfile decode(CommuteMapper.PlaceRow row) {
        try {
            return json.readValue(row.profile(), PlaceProfile.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Invalid saved commute", e);
        }
    }

    public PlaceProfile getPlace(String id) {
        var row = mapper.place(id);
        if (row == null) throw ApiException.missing("COMMUTE_NOT_FOUND", "저장된 장소 동선이 없습니다.");
        return decode(row);
    }

    @Transactional
    public PlaceProfile savePlace(String id, PlaceProfile input) {
        if (input.places() == null || input.places().size() != 2 || input.transport() == null
                || input.avoidTags() == null || input.avoidTags().size() > 4 || input.avoidTags().stream().anyMatch(java.util.Objects::isNull)) {
            throw ApiException.invalid("직장, 집과 이동 설정을 확인해 주세요.");
        }
        for (var place : input.places()) {
            if (place == null || place.name() == null || place.name().isBlank() || place.name().length() > 200
                    || place.address() == null || place.address().length() > 500
                    || place.lat() == null || !Double.isFinite(place.lat()) || Math.abs(place.lat()) > 90
                    || place.lng() == null || !Double.isFinite(place.lng()) || Math.abs(place.lng()) > 180) {
                throw ApiException.invalid("장소 이름, 주소와 좌표를 확인해 주세요.");
            }
        }
        var work = input.places().get(0);
        var home = input.places().get(1);
        if (work.lat().equals(home.lat()) && work.lng().equals(home.lng())) {
            throw ApiException.invalid("직장과 집을 서로 다른 위치로 선택해 주세요.");
        }
        if (accounts.lockAccount(id) == null) throw ApiException.unauthorized("로그인이 필요합니다.");
        try {
            mapper.savePlace(id, json.writeValueAsString(input));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize commute", e);
        }
        return input;
    }
}
