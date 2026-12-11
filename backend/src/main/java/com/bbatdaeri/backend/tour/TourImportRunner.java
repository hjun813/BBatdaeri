package com.bbatdaeri.backend.tour;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;

@Component
@Profile("tour-import")
@ConditionalOnNotWebApplication
class TourImportRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(TourImportRunner.class);
    private final TourPlaceImport importer;
    private final String types;
    private final TourRegion region;

    TourImportRunner(TourPlaceImport importer, @Value("${bbatdaeri.tour-import.content-types}") String types,
                     @Value("${bbatdaeri.tour-import.region}") String region) {
        this.importer = importer;
        this.types = types;
        this.region = TourRegion.parse(region);
    }

    @Override
    public void run(ApplicationArguments arguments) {
        var categories = Arrays.stream(types.split(",", -1)).map(PlaceType::fromId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        var result = importer.collect(categories, region);
        log.info("{} TourAPI 수집 완료. 저장 처리 {}건, 유효하지 않아 건너뜀 {}건.",
                region.label(), result.processed(), result.skipped());
    }
}
