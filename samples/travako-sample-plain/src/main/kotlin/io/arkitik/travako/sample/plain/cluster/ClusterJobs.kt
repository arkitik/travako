package io.arkitik.travako.sample.plain.cluster

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample.plain.cluster.jobs")

private const val FLAKY_FAILURES = 2
private const val SLOW_WORK_MILLIS = 5_000L
private const val SLOW_STEP_MILLIS = 100L

/** The handlers every node registers: a handler is a name bound to code, the same on all nodes. */
internal fun clusterHandlers(node: () -> Travako): Map<String, Job> = mapOf(
    "ping" to Job { ctx -> log.info("ping from {} (fire {})", ctx.runnerId, ctx.scheduledAt) },
    "flaky" to Job { ctx -> flaky(ctx) },
    "slow" to Job { ctx -> slow(ctx) },
    "countdown" to Job { ctx -> countdown(ctx, node()) },
    "once" to Job { ctx -> log.info("one-shot ran on {} with params {}", ctx.runnerId, ctx.params) },
)

// Fails on the first two tries and succeeds on the third; idempotencyKey is the same on all three.
private fun flaky(ctx: JobContext) {
    log.info("flaky try {} key={}", ctx.attempt, ctx.idempotencyKey)
    check(ctx.attempt > FLAKY_FAILURES) { "flaky failure on try ${ctx.attempt}" }
}

// Needs 5 s but the job allows 1 s: the engine interrupts it and sets isCancelled.
private fun slow(ctx: JobContext) {
    var spent = 0L
    while (spent < SLOW_WORK_MILLIS && !ctx.isCancelled) {
        Thread.sleep(SLOW_STEP_MILLIS)
        spent += SLOW_STEP_MILLIS
    }
    log.info("slow stopped after {} ms, cancelled={}", spent, ctx.isCancelled)
}

// A recursive job: each run schedules the next one as a new one-shot job, until the counter reaches zero.
// The next job needs a new key, because a running job's own row is not rewritten.
private fun countdown(ctx: JobContext, travako: Travako) {
    val left = ctx.params.getValue("left").toInt()
    log.info("countdown {} on {}", left, ctx.runnerId)
    if (left > 0) travako.schedule(countdownJob(left - 1, Duration.ofSeconds(1)))
}

private fun countdownJob(left: Int, delay: Duration): JobSpec = jobSpec("countdown-$left", "countdown") {
    schedule(Schedule.once(Instant.now().plus(delay)))
    param("left", left.toString())
}

/** The jobs both nodes declare. Declaring the same job on every node is safe: the store keeps one row per key. */
internal fun clusterJobs(): List<JobSpec> = recurringJobs() + oneOffJobs()

private fun recurringJobs(): List<JobSpec> = listOf(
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
)

private fun oneOffJobs(): List<JobSpec> = listOf(
    countdownJob(3, Duration.ofSeconds(2)),
    jobSpec("one-shot", "once") {
        schedule(Schedule.once(Instant.now().plusSeconds(3)))
        param("greeting", "hello")
    },
)
