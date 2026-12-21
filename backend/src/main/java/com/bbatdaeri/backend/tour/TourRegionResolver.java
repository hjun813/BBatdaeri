package com.bbatdaeri.backend.tour;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class TourRegionResolver {
    private static final Map<String, String> PROVINCE_ALIASES = Map.of(
            "경상남도", "경남", "경상북도", "경북", "충청남도", "충남", "충청북도", "충북",
            "전북특별자치도", "전북", "전남광주통합특별시", "전남");
    private static final List<Map.Entry<String, String>> SEOUL_SPOT_ALIASES = List.of(
            Map.entry("성수", "SEOUL_SEONGDONG"),
            Map.entry("성동", "SEOUL_SEONGDONG"),
            Map.entry("서울숲", "SEOUL_SEONGDONG"),
            Map.entry("왕십리", "SEOUL_SEONGDONG"),
            Map.entry("강남", "KR_11680"),
            Map.entry("역삼", "KR_11680"),
            Map.entry("선릉", "KR_11680"),
            Map.entry("삼성", "KR_11680"),
            Map.entry("코엑스", "KR_11680"),
            Map.entry("압구정", "KR_11680"),
            Map.entry("청담", "KR_11680"),
            Map.entry("신사", "KR_11680"),
            Map.entry("가로수길", "KR_11680"),
            Map.entry("홍대", "KR_11440"),
            Map.entry("마포", "KR_11440"),
            Map.entry("합정", "KR_11440"),
            Map.entry("연남", "KR_11440"),
            Map.entry("망원", "KR_11440"),
            Map.entry("상수", "KR_11440"),
            Map.entry("종로", "KR_11110"),
            Map.entry("광화문", "KR_11110"),
            Map.entry("대학로", "KR_11110"),
            Map.entry("혜화", "KR_11110"),
            Map.entry("익선", "KR_11110"),
            Map.entry("북촌", "KR_11110"),
            Map.entry("삼청", "KR_11110"),
            Map.entry("인사동", "KR_11110"),
            Map.entry("서촌", "KR_11110"),
            Map.entry("명동", "KR_11140"),
            Map.entry("을지로", "KR_11140"),
            Map.entry("충무로", "KR_11140"),
            Map.entry("동대문", "KR_11140"),
            Map.entry("용산", "KR_11170"),
            Map.entry("이태원", "KR_11170"),
            Map.entry("한남", "KR_11170"),
            Map.entry("해방촌", "KR_11170"),
            Map.entry("잠실", "KR_11710"),
            Map.entry("송파", "KR_11710"),
            Map.entry("석촌", "KR_11710"),
            Map.entry("롯데월드", "KR_11710"),
            Map.entry("서초", "KR_11650"),
            Map.entry("교대", "KR_11650"),
            Map.entry("반포", "KR_11650"),
            Map.entry("양재", "KR_11650"),
            Map.entry("여의도", "KR_11560"),
            Map.entry("영등포", "KR_11560"),
            Map.entry("문래", "KR_11560"),
            Map.entry("더현대", "KR_11560"),
            Map.entry("노원", "KR_11350"),
            Map.entry("중계", "KR_11350"),
            Map.entry("하계", "KR_11350"),
            Map.entry("공릉", "KR_11350")
    );
    private final TourRegionMapper regions;

    public TourRegionResolver(TourRegionMapper regions) {
        this.regions = regions;
    }

    public String resolve(String text, String previous) {
        String compact = text.replaceAll("\\s+", "");
        for (var alias : SEOUL_SPOT_ALIASES) {
            if (compact.contains(alias.getKey())) {
                return alias.getValue();
            }
        }
        List<Match> matches = regions.findAll().stream().map(region -> match(region, compact))
                .filter(match -> match.length() > 0).toList();
        if (matches.isEmpty()) {
            return previous;
        }
        if (matches.stream().anyMatch(Match::provinceMentioned)) {
            matches = matches.stream().filter(Match::provinceMentioned).toList();
        }
        int longest = matches.stream().mapToInt(Match::length).max().orElseThrow();
        List<Match> strongest = matches.stream().filter(match -> match.length() == longest).toList();
        return strongest.size() == 1 ? strongest.getFirst().code() : null;
    }

    private Match match(TourRegionMapper.Region region, String text) {
        String full = region.districtName().replace(" ", "");
        // Some TourAPI districts are supplied as "창원시 의창구".
        String[] names = region.districtName().split("\\s+");
        String shortName = names[names.length - 1].replaceFirst("[시군구]$", "");
        String province = region.provinceName()
                .replaceFirst("(통합특별시|특별자치시|특별자치도|특별시|광역시|도)$", "");
        boolean provinceMentioned = text.contains(province)
                || text.contains(PROVINCE_ALIASES.getOrDefault(region.provinceName(), province));
        int length = text.contains(full) ? full.length() : 0;
        if (length == 0 && TourRegion.SEJONG.equals(region.areaCode().replace("KR_", "")) && provinceMentioned) {
            length = province.length();
        }
        if (length == 0 && (shortName.length() >= 3 || (shortName.length() >= 2 && provinceMentioned))
                && text.contains(shortName)) {
            length = shortName.length();
        }
        return new Match(region.areaCode(), length, provinceMentioned);
    }

    private record Match(String code, int length, boolean provinceMentioned) {}
}
