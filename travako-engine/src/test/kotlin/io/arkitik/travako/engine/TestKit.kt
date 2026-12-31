package io.arkitik.travako.engine

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import io.arkitik.travako.store.tck.MutableClock
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

internal const val CLUSTER = "c"

internal val EVERY_MINUTE: Schedule = Schedule.every(Duration.ofMinutes(1))

internal val REQUEST = ClaimRequest(CLUSTER, "r1", setOf("h"), emptySet(), emptySet(), 10, Duration.ofSeconds(30))

internal fun spec(key: String = "job", handler: String = "h", schedule: Schedule = EVERY_MINUTE): JobSpec =
    JobSpec(key, handler, schedule)

/** An in-memory store on a settable clock, plus a way to get a claim for a spec. */
internal class StoreKit(val clock: MutableClock = MutableClock(), val store: TravakoStore = InMemoryStore(clock)) {
    fun claim(spec: JobSpec = spec(), at: Instant = clock.instant()): Claim {
        store.upsertJob(NewJob(CLUSTER, spec, at))
        return store.claimDue(REQUEST.copy(handlers = setOf(spec.handler))).claims.single()
    }
}

/** Everything Travako logs, at any level, while [block] runs. */
internal fun captureLogs(block: () -> Unit): List<ILoggingEvent> {
    val logger = LoggerFactory.getLogger("io.arkitik.travako") as Logger
    val appender = ListAppender<ILoggingEvent>().apply { start() }
    val level = logger.level
    logger.level = Level.DEBUG
    logger.addAppender(appender)
    try {
        block()
    } finally {
        logger.detachAppender(appender)
        logger.level = level
    }
    return appender.list.toList()
}

/** Remembers every listener event as text. */
internal class Recorder : TravakoListener {
    val events = CopyOnWriteArrayList<String>()

    override fun onClaimed(ctx: JobContext) { events += "claimed:${ctx.jobKey}" }

    override fun onStarted(ctx: JobContext) { events += "started:${ctx.jobKey}" }

    override fun onSucceeded(ctx: JobContext, took: Duration) { events += "succeeded:${ctx.jobKey}" }

    override fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {
        events += "failed:${ctx.jobKey}:${error.message}:retry=$willRetry"
    }

    override fun onSkipped(jobKey: String, scheduledAt: Instant) { events += "skipped:$jobKey" }

    override fun onMisfire(jobKey: String, scheduledAt: Instant) { events += "misfire:$jobKey" }

    override fun onLeaseLost(ctx: JobContext) { events += "leaseLost:${ctx.jobKey}" }

    override fun onHandlerMissing(jobKey: String, handler: String) { events += "missing:$jobKey:$handler" }

    override fun onStoreError(operation: String, error: Throwable) { events += "storeError:$operation" }
}
