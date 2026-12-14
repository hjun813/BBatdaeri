package com.bbatdaeri.backend.commute;

import com.bbatdaeri.backend.auth.mapper.AuthMapper;
import com.bbatdaeri.backend.commute.CommuteDtos.Commute;
import com.bbatdaeri.backend.commute.CommuteDtos.CommuteInput;
import com.bbatdaeri.backend.commute.CommuteDtos.Station;
import com.bbatdaeri.backend.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CommuteService {
    private final CommuteMapper mapper;
    private final AuthMapper accounts;

    public CommuteService(CommuteMapper mapper, AuthMapper accounts) {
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
}
