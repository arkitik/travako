package io.arkitik.travako.sample

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration
import java.time.Instant

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample")

private val RUN_AFTER: Duration = Duration.ofSeconds(10)

/** Registers a job while the application is running, through the `Travako` bean of the starter. */
@Configuration(proxyBeanMethods = false)
public class RuntimeJobExample {

    /** The handler. Its bean name, `report`, is what a job refers to. */
    @Bean
    public fun report(): Job = Job { context: JobContext ->
        log.info("report {} ran on {}", context.params["reportId"], context.runnerId)
    }

    /** Runs once at startup. In a real application, call `schedule` from a service or a controller. */
    @Bean
    public fun scheduleReport(travako: Travako): ApplicationRunner = ApplicationRunner {
        val job = JobSpec.builder("report-42", "report")
            .schedule(Schedule.once(Instant.now().plus(RUN_AFTER)))
            .param("reportId", "42")
            .build()
        travako.schedule(job)
        log.info("report-42 scheduled, it runs in {} seconds", RUN_AFTER.seconds)
    }
}
