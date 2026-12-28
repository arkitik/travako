package io.arkitik.travako.sample.plain.cluster

import io.arkitik.travako.Travako
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample.plain.cluster")

private const val DEFAULT_SECONDS = 40L
private const val MILLIS = 1_000L

private fun node(id: String, store: TravakoStore, counts: ConcurrentHashMap<String, AtomicInteger>): Travako {
    val self = AtomicReference<Travako>()
    val builder = TravakoEngine.builder().cluster("sample-cluster").runnerId(id).store(store)
        .listener(RunLog(id, counts))
    clusterHandlers { self.get() }.forEach { (name, job) -> builder.handler(name, job) }
    clusterJobs().forEach { builder.job(it) }
    return builder.build().also {
        self.set(it)
        it.start()
    }
}

/**
 * Two nodes of one cluster in one JVM, sharing one in-memory store. Every due job runs on exactly one of them. Halfway
 * through, node-a shuts down gracefully and node-b carries on alone. The first argument is the run time in seconds.
 */
public fun main(args: Array<String>) {
    val seconds = args.firstOrNull()?.toLongOrNull() ?: DEFAULT_SECONDS
    val counts = ConcurrentHashMap<String, AtomicInteger>()
    val store = InMemoryStore()
    val nodeA = node("node-a", store, counts)
    val nodeB = node("node-b", store, counts)
    log.info("two nodes started, running for {} s; node-a stops after {} s", seconds, seconds / 2)

    Thread.sleep(seconds / 2 * MILLIS)
    log.info("stopping node-a gracefully")
    nodeA.close()
    Thread.sleep((seconds - seconds / 2) * MILLIS)
    summarize(nodeB, counts)
}

private fun summarize(node: Travako, counts: ConcurrentHashMap<String, AtomicInteger>) {
    node.list().forEach { log.info("job {} status={} next={}", it.key, it.status, it.nextFireAt) }
    node.close()
    counts.toSortedMap().forEach { (name, count) -> log.info("finished runs {} = {}", name, count.get()) }
}
