package com.bbatdaeri.backend.tour;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("tour-import")
@ConditionalOnNotWebApplication
class TourImportRunner implements ApplicationRunner {
    private final TourBatch batch;

    TourImportRunner(TourBatch batch) {
        this.batch = batch;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        batch.run();
    }
}
