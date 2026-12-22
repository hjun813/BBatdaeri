package com.bbatdaeri.backend.batch;

import com.bbatdaeri.backend.event.EventBatch;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.tour.TourBatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.concurrent.CompletableFuture;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class ScheduledImports {
    private static final Logger log = LoggerFactory.getLogger(ScheduledImports.class);
    private final TourBatch tour;
    private final EventBatch events;
    private final PlaceMapper placeMapper;
    private final boolean importOnStartup;

    ScheduledImports(TourBatch tour, EventBatch events, PlaceMapper placeMapper,
                     @Value("${bbatdaeri.import-on-startup:false}") boolean importOnStartup) {
        this.tour = tour;
        this.events = events;
        this.placeMapper = placeMapper;
        this.importOnStartup = importOnStartup;
    }

    @Scheduled(cron = "${bbatdaeri.tour-import.cron}", zone = "Asia/Seoul")
    void places() {
        tour.runIfConfigured();
    }

    @Scheduled(cron = "${bbatdaeri.events.kopis-cron}", zone = "Asia/Seoul")
    void performances() {
        events.kopisIfConfigured();
    }

    @Scheduled(cron = "${bbatdaeri.events.curated-cron}", zone = "Asia/Seoul")
    void curatedSchedule() {
        events.curated();
    }

    @EventListener(ApplicationReadyEvent.class)
    void initialBootstrap() {
        CompletableFuture.runAsync(() -> {
            try {
                long existing = placeMapper.countActiveNonEventPlaces();
                log.info("초기 장소 데이터 확인: {}건 (importOnStartup={})", existing, importOnStartup);
                if (importOnStartup || existing < 50) {
                    log.info("TourAPI 초기 장소 수집을 시작합니다.");
                    tour.runIfConfigured();
                }
            } catch (Exception e) {
                log.warn("초기 TourAPI 장소 수집 중 오류: {}", e.getMessage());
            }
        });
        CompletableFuture.runAsync(() -> {
            try {
                events.kopisIfConfigured();
            } catch (Exception e) {
                log.warn("초기 KOPIS 공연 수집 중 오류: {}", e.getMessage());
            }
        });
    }
}
