package com.bbatdaeri.backend.tour;

import com.bbatdaeri.backend.batch.BatchLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;

@Component
public class TourBatch {
    private static final Logger log = LoggerFactory.getLogger(TourBatch.class);
    private final BatchLock lock;
    private final TourPlaceImport importer;
    private final String types;
    private final String region;

    TourBatch(BatchLock lock, TourPlaceImport importer, @Value("${bbatdaeri.tour-import.content-types}") String types,
              @Value("${bbatdaeri.tour-import.region}") String region) {
        this.lock = lock;
        this.importer = importer;
        this.types = types;
        this.region = region;
    }

    public void run() {
        lock.run("tour", () -> {
            var scope = TourRegion.parse(region);
            var categories = Arrays.stream(types.split(",", -1)).map(PlaceType::fromId)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            var result = importer.collect(categories, scope);
            log.info("{} TourAPI 수집 완료. 저장 처리 {}건, 유효하지 않아 건너뜀 {}건.",
                    scope.label(), result.processed(), result.skipped());
        });
    }
}
