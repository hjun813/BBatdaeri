package com.bbatdaeri.backend.tour;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class TourRegionResolver {
    private static final Map<String, String> PROVINCE_ALIASES = Map.of(
            "경상남도", "경남", "경상북도", "경북", "충청남도", "충남", "충청북도", "충북",
            "전북특별자치도", "전북", "전남광주통합특별시", "전남");
    private final TourRegionMapper regions;

    public TourRegionResolver(TourRegionMapper regions) {
        this.regions = regions;
    }

    public String resolve(String text, String previous) {
        String compact = text.replaceAll("\\s+", "");
        if (compact.equals("성수") || compact.equals("성동") || compact.contains("성수동") || compact.contains("성수에서") || compact.contains("성수역")
                || compact.contains("성동구") || compact.contains("성동에서")) {
            return "SEOUL_SEONGDONG";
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
