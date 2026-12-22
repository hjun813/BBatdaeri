package com.bbatdaeri.backend.batch;

import com.bbatdaeri.backend.event.EventBatch;
import com.bbatdaeri.backend.tour.TourBatch;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class ScheduledImports {
    private final TourBatch tour;
    private final EventBatch events;

    ScheduledImports(TourBatch tour, EventBatch events) {
        this.tour = tour;
        this.events = events;
    }

    @Scheduled(cron = "${bbatdaeri.tour-import.cron}", zone = "Asia/Seoul")
    void places() {
        tour.run();
    }

    @Scheduled(cron = "${bbatdaeri.events.kopis-cron}", zone = "Asia/Seoul")
    void performances() {
        events.kopisIfConfigured();
    }

    @Scheduled(cron = "${bbatdaeri.events.curated-cron}", zone = "Asia/Seoul")
    void curatedSchedule() {
        events.curated();
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("local")
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    static class LocalEventImport {
        private final EventBatch events;

        LocalEventImport(EventBatch events) {
            this.events = events;
        }

        @Scheduled(initialDelay = 1000)
        void initialPerformances() {
            events.kopisIfConfigured();
        }
    }
}
