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
    private final String serviceKey;

    TourBatch(BatchLock lock, TourPlaceImport importer, @Value("${bbatdaeri.tour-import.content-types}") String types,
              @Value("${bbatdaeri.tour-import.region}") String region,
              @Value("${bbatdaeri.tour-import.service-key:}") String serviceKey) {
        this.lock = lock;
        this.importer = importer;
        this.types = types;
        this.region = region;
        this.serviceKey = serviceKey == null ? "" : serviceKey.strip();
    }

    public void runIfConfigured() {
        if (serviceKey.isEmpty()) {
            log.info("BBATDAERI_TOUR_API_KEY가 비어 있어 TourAPI 초기 수집을 건너뜁니다.");
            return;
        }
        run();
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
