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

private val HEARTBEAT_EVERY: Duration = Duration.ofSeconds(5)

private const val BATCH_JOB_COUNT = 100
private val BATCH_EVERY: Duration = Duration.ofMinutes(1)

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

    /** One handler shared by all the batch jobs; the job key says which one ran. */
    @Bean
    public fun batch(): Job = Job { context: JobContext ->
        log.info("{} ran on {}", context.jobKey, context.runnerId)
    }

    /** `batch-001` to `batch-100`, each every minute. */
    @Bean
    public fun batchSpecs(): List<JobSpec> = (1..BATCH_JOB_COUNT).map { number ->
        val key = "batch-" + number.toString().padStart(BATCH_JOB_COUNT.toString().length, '0')
        JobSpec.builder(key, "batch").schedule(Schedule.every(BATCH_EVERY)).build()
    }

    @Bean
    public fun sampleSpecs(): List<JobSpec> = listOf(
        JobSpec.builder("heartbeat-log", "heartbeatLog").schedule(Schedule.every(HEARTBEAT_EVERY)).build(),
        JobSpec.builder("cleanup", "cleanup").schedule(Schedule.cron("0 */1 * * * *")).build(),
    )
}
