package io.arkitik.travako.deploy.sample

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant

private val log = LoggerFactory.getLogger("sample.jobs")

private const val FLAKY_FAILURES = 2
private const val SLOW_WORK_MILLIS = 5_000L
private const val SLOW_STEP_MILLIS = 100L

/** The handlers every node registers: a handler is a name bound to code, the same on all nodes. */
internal fun sampleHandlers(node: () -> Travako): Map<String, Job> = mapOf(
    "ping" to Job { ctx -> log.info("ping from {} (fire {})", ctx.runnerId, ctx.scheduledAt) },
    // Fails on the first two tries and succeeds on the third; idempotencyKey is the same on all three.
    "flaky" to Job { ctx ->
        log.info("flaky try {} key={}", ctx.attempt, ctx.idempotencyKey)
        check(ctx.attempt > FLAKY_FAILURES) { "flaky failure on try ${ctx.attempt}" }
    },
    // Needs 5 s but the job allows 1 s: the engine interrupts it and sets isCancelled.
    "slow" to Job { ctx ->
        var spent = 0L
        while (spent < SLOW_WORK_MILLIS && !ctx.isCancelled) {
            Thread.sleep(SLOW_STEP_MILLIS)
            spent += SLOW_STEP_MILLIS
        }
        log.info("slow stopped after {} ms, cancelled={}", spent, ctx.isCancelled)
    },
    // A recursive job: each run schedules the next one as a new one-shot job, until the counter reaches zero.
    // The next job needs a new key, because a running job's own row is not rewritten.
    "countdown" to Job { ctx ->
        val left = ctx.params.getValue("left").toInt()
        log.info("countdown {} on {}", left, ctx.runnerId)
        if (left > 0) {
            node().schedule(
                jobSpec("countdown-${left - 1}", "countdown") {
                    schedule(Schedule.once(Instant.now().plusSeconds(1)))
                    param("left", (left - 1).toString())
                },
            )
        }
    },
    "once" to Job { ctx -> log.info("one-shot ran on {} with params {}", ctx.runnerId, ctx.params) },
)

/** The jobs both nodes declare. Declaring the same job on every node is safe: the store keeps one row per key. */
internal fun sampleJobs(): List<JobSpec> = listOf(
    jobSpec("every-2s", "ping") { schedule(Schedule.every(Duration.ofSeconds(2))) },
    jobSpec("cron-5s", "ping") { schedule(Schedule.cron("*/5 * * * * *")) },
    jobSpec("flaky-report", "flaky") {
        schedule(Schedule.every(Duration.ofSeconds(15)))
        maxAttempts(3)
        backoff(Duration.ofSeconds(1))
    },
    jobSpec("slow-sync", "slow") {
        schedule(Schedule.every(Duration.ofSeconds(12)))
        timeout(Duration.ofSeconds(1))
    },
    jobSpec("countdown-3", "countdown") {
        schedule(Schedule.once(Instant.now().plusSeconds(2)))
        param("left", "3")
    },
    jobSpec("one-shot", "once") {
        schedule(Schedule.once(Instant.now().plusSeconds(3)))
        param("greeting", "hello")
    },
)
