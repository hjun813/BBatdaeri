package com.bbatdaeri.backend.event;

import com.bbatdaeri.backend.batch.BatchLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

@Component
public class EventBatch {
    private static final Logger log = LoggerFactory.getLogger(EventBatch.class);
    private final BatchLock lock;
    private final KopisClient kopisClient;
    private final KopisImport kopis;
    private final EventImport events;
    private final String curatedPath;

    EventBatch(BatchLock lock, KopisClient kopisClient, KopisImport kopis, EventImport events,
               @Value("${bbatdaeri.events.curated-file}") String curatedPath) {
        this.lock = lock;
        this.kopisClient = kopisClient;
        this.kopis = kopis;
        this.events = events;
        this.curatedPath = curatedPath;
    }

    public void kopis() {
        lock.run("kopis", () -> log.info("KOPIS 회차 수집 완료. {}건 처리.", kopis.run()));
    }

    public void kopisIfConfigured() {
        if (kopisClient.configured()) {
            kopis();
        }
    }

    public void curated() {
        if (curatedPath.isBlank()) {
            throw new IllegalStateException("BBATDAERI_EVENT_FILE에 검수한 시간표 JSON 경로를 설정해 주세요.");
        }
        lock.run("curated-events", () -> log.info("검수 회차 수집 완료. {}건 처리.", events.curated(Path.of(curatedPath))));
    }
}
