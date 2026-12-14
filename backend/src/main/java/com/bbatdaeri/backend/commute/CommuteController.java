package com.bbatdaeri.backend.commute;

import com.bbatdaeri.backend.commute.CommuteDtos.Commute;
import com.bbatdaeri.backend.commute.CommuteDtos.CommuteInput;
import com.bbatdaeri.backend.commute.CommuteDtos.Station;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "역 검색·출퇴근 동선")
@SecurityRequirement(name = "bearerAuth")
public class CommuteController {
    private final CommuteService commutes;

    public CommuteController(CommuteService commutes) {
        this.commutes = commutes;
    }

    @GetMapping("/stops")
    @Operation(summary = "도시철도 역 이름 검색")
    public List<Station> search(@RequestParam @Parameter(example = "성수") String query,
                                @RequestParam(defaultValue = "20") int limit) {
        return commutes.search(query, limit);
    }

    @GetMapping("/users/me/commute")
    @Operation(summary = "내 출퇴근 동선 조회")
    public Commute get(Principal user) {
        return commutes.get(user.getName());
    }

    @PutMapping("/users/me/commute")
    @Operation(summary = "내 출퇴근 동선 저장", description = "역 검색 결과의 ID로 회사·집 근처 역을 저장합니다.")
    public Commute save(Principal user, @RequestBody CommuteInput input) {
        return commutes.save(user.getName(), input);
    }
}
