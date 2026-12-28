package io.arkitik.travako.sample.plain.cluster

import io.arkitik.travako.JobContext
import io.arkitik.travako.TravakoListener
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample.plain.cluster.events")

/** Logs the engine events of one node and counts finished runs per node and job, for the summary. */
internal class RunLog(
    private val node: String,
    private val counts: ConcurrentHashMap<String, AtomicInteger>,
) : TravakoListener {
    override fun onSucceeded(ctx: JobContext, took: Duration) {
        counts.computeIfAbsent("$node/${ctx.jobKey}") { AtomicInteger() }.incrementAndGet()
        log.info("[{}] {} succeeded in {} ms (try {})", node, ctx.jobKey, took.toMillis(), ctx.attempt)
    }

    override fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {
        log.warn("[{}] {} failed on try {}: {} (retry={})", node, ctx.jobKey, ctx.attempt, error.message, willRetry)
    }
}
