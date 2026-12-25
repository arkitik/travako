package io.arkitik.travako.sample

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample")

/** Logs which node ran it, so the take-over after `kill -9` is visible in the output. */
@Configuration(proxyBeanMethods = false)
public class SampleJobs {

    @Bean
    public fun heartbeatLog(): Job = Job { context: JobContext ->
        log.info("heartbeat-log ran on {} (attempt {})", context.runnerId, context.attempt)
    }

    @Bean
    public fun cleanup(): Job = Job { context: JobContext ->
        log.info("cleanup ran on {}", context.runnerId)
    }

    @Bean
    public fun sampleSpecs(): List<JobSpec> = listOf(
        JobSpec.builder("heartbeat-log", "heartbeatLog").schedule(Schedule.every(Duration.ofSeconds(5))).build(),
        JobSpec.builder("cleanup", "cleanup").schedule(Schedule.cron("0 */1 * * * *")).build(),
    )
}
