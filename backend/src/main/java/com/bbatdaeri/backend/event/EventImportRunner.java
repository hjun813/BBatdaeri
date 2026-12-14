package com.bbatdaeri.backend.event;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
@Profile({"kopis-import", "event-import"})
@ConditionalOnNotWebApplication
class EventImportRunner implements ApplicationRunner {
    private final EventBatch batch;
    private final Environment environment;

    EventImportRunner(EventBatch batch, Environment environment) {
        this.batch = batch;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (environment.acceptsProfiles(Profiles.of("kopis-import"))) {
            batch.kopis();
        }
        if (environment.acceptsProfiles(Profiles.of("event-import"))) {
            batch.curated();
        }
    }
}
