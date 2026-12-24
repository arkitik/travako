package io.arkitik.travako.store.exposed

import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

private val QUARANTINE: Duration = Duration.ofMinutes(5)
private const val MAX_QUARANTINED = 500

/**
 * Job rows that could not be read, kept out of the claim candidates for a while so that they neither fill the
 * candidate window nor log an error on every poll. A row is logged once when it is first found damaged and again only
 * after the quarantine has run out and it is still damaged. The registry is per store object and bounded.
 */
internal class DamagedRows(private val nanoTime: () -> Long = System::nanoTime) {
    private val log = LoggerFactory.getLogger(DamagedRows::class.java)
    private val until = ConcurrentHashMap<Pair<String, String>, Long>()

    /** Records the damaged row; logs it unless it is already in quarantine, and says whether it logged. */
    fun report(cluster: String, key: String, reason: String?): Boolean {
        val now = nanoTime()
        val previous = until.put(cluster to key, now + QUARANTINE.toNanos())
        val first = previous == null || previous < now
        if (first) log.error("Skipping the damaged job row {}/{}: {}", cluster, key, reason)
        if (until.size > MAX_QUARANTINED) until.entries.minByOrNull { it.value }?.let { until.remove(it.key) }
        return first
    }

    fun clear(cluster: String, key: String) {
        until.remove(cluster to key)
    }

    /** The keys of [cluster] that are in quarantine now. */
    fun keys(cluster: String): List<String> {
        val now = nanoTime()
        return until.entries.filter { it.key.first == cluster && it.value > now }.map { it.key.second }
    }
}
