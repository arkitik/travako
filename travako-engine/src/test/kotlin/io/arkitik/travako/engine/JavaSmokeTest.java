package io.arkitik.travako.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.arkitik.travako.JobSpec;
import io.arkitik.travako.JobStatus;
import io.arkitik.travako.Schedule;
import io.arkitik.travako.Travako;
import io.arkitik.travako.store.memory.InMemoryStore;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Design goal 6 (research R12): the engine is usable from plain Java, with no Kotlin-only syntax. */
class JavaSmokeTest {
    @Test
    void javaCodeBuildsAnEngineSchedulesAJobAndSeesItRun() throws InterruptedException {
        CountDownLatch ran = new CountDownLatch(1);
        try (Travako travako = TravakoEngine.builder()
                .cluster("java")
                .store(new InMemoryStore())
                .handler("work", ctx -> ran.countDown())
                .build()) {
            travako.start();
            travako.schedule(JobSpec.builder("once", "work").schedule(Schedule.once(Instant.now())).build());
            assertTrue(ran.await(10, TimeUnit.SECONDS), "the job did not run");
        }
    }

    @Test
    void javaCodeCanManageJobsAndSchedules() {
        try (Travako travako = TravakoEngine.builder()
                .cluster("java").store(new InMemoryStore()).handler("work", ctx -> { }).build()) {
            JobSpec spec = JobSpec.builder("rate", "work")
                    .schedule(Schedule.every(Duration.ofHours(1))).maxAttempts(3).build();
            assertTrue(travako.scheduleIfAbsent(spec));
            assertEquals(JobStatus.WAITING, travako.get("rate").getStatus());
            assertTrue(travako.pause("rate"));
            Schedule.Cron cron = (Schedule.Cron) travako
                    .schedule(JobSpec.builder("hourly", "work").schedule(Schedule.cron("0 0 * * * *")).build())
                    .getSchedule();
            assertEquals("0 0 * * * *", cron.getExpression());
            assertEquals(ZoneOffset.UTC, cron.getZone());
            assertTrue(travako.handlers().contains("work"));
        }
    }
}
