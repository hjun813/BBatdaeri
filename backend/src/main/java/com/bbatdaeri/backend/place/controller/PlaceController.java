package com.bbatdaeri.backend.place.controller;

import com.bbatdaeri.backend.error.ApiError;
import com.bbatdaeri.backend.place.dto.PlaceDetailResponse;
import com.bbatdaeri.backend.place.dto.PlaceRegionResponse;
import com.bbatdaeri.backend.place.dto.PlaceSummaryResponse;
import com.bbatdaeri.backend.place.service.PlaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/places")
@Tag(name = "장소", description = "추천에 사용하는 자체 장소 정보")
public class PlaceController {

    private final PlaceService placeService;

    public PlaceController(PlaceService placeService) {
        this.placeService = placeService;
    }

    @GetMapping
    @Operation(
            summary = "탐색용 장소 목록 조회",
            description = "지도 및 탐색 화면에 표시할 활성 장소 목록을 카테고리·지역·검색어 기준으로 조회합니다."
    )
    public List<PlaceSummaryResponse> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String areaCode,
            @RequestParam(required = false) String areaPrefix,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(defaultValue = "60") int limit) {
        return placeService.search(category, areaCode, areaPrefix, query, lat, lng, limit);
    }

    @GetMapping("/region")
    @Operation(
            summary = "좌표 기반 지역 코드 조회",
            description = "사용자가 설정한 직장·집 좌표를 기준으로 가장 가까운 행정구역 지역 코드를 반환합니다."
    )
    public ResponseEntity<PlaceRegionResponse> resolveRegion(
            @RequestParam double lat,
            @RequestParam double lng) {
        PlaceRegionResponse region = placeService.resolveRegion(lat, lng);
        return region == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(region);
    }

    @GetMapping("/{placeId}")
    @Operation(
            summary = "장소 상세 조회",
            description = "활성 장소의 좌표와 요일별·날짜별 운영 정보를 반환합니다. weekday는 월요일 1부터 일요일 7까지입니다.",
            security = @SecurityRequirement(name = "bearerAuth")
    )
    @ApiResponse(responseCode = "200", description = "장소 정보 조회 성공", content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = PlaceDetailResponse.class),
            examples = @ExampleObject(name = "장소 예시", value = """
                    {
                      "placeId": "demo-bookshop",
                      "name": "예시 독립서점",
                      "category": "CULTURE",
                      "latitude": 37.544100,
                      "longitude": 127.055300,
                      "hours": [
                        {"weekday": 5, "serviceDate": null, "startMinute": 720,
                         "endMinute": 1260, "lastEntryMinute": 1230, "closed": false}
                      ],
                      "verifiedAt": null
                    }
                    """)))
    @ApiResponse(responseCode = "401", description = "유효한 로그인 정보가 없음", content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiError.class),
            examples = @ExampleObject(value = """
                    {"code": "AUTH_REQUIRED", "message": "로그인이 필요합니다.", "traceId": "request-trace-id"}
                    """)))
    @ApiResponse(responseCode = "404", description = "존재하지 않거나 비활성 상태인 장소", content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiError.class),
            examples = @ExampleObject(value = """
                    {"code": "PLACE_NOT_FOUND", "message": "장소를 찾을 수 없습니다.", "traceId": "request-trace-id"}
                    """)))
    public PlaceDetailResponse getDetail(
            @Parameter(description = "자체 장소 ID", example = "demo-bookshop") @PathVariable String placeId) {
        return placeService.getDetail(placeId);
    }
}
