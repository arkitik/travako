package io.arkitik.travako.spring

import io.arkitik.travako.store.exposed.ExposedStoreConfig
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException
import java.time.Duration

private const val LEASE_HEARTBEATS = 3L

/** The rules between and inside the settings (data-model.md); a broken rule names the key (FR-002, FR-009). */
internal object PropertyRules {
    fun validate(p: TravakoProperties): TravakoProperties {
        if (p.cluster.isNullOrBlank()) {
            reject("cluster", p.cluster, "is required: it names the group of runners that share the jobs")
        }
        if (p.runnerId?.isBlank() == true) reject("runner-id", p.runnerId, "must not be blank when it is set")
        atLeast("workers", p.workers, 1)
        poll(p.poll)
        timings(p)
        housekeeping(p.housekeeping)
        if (p.classHandlers.instantiatePackages.any { it.isBlank() }) {
            reject("class-handlers.instantiate-packages", p.classHandlers.instantiatePackages, "has a blank entry")
        }
        notNegative("class-handlers.negative-cache", p.classHandlers.negativeCache)
        return p
    }

    /** The store's own prefix rule, with the setting name added to its message. */
    fun storeConfig(exposed: TravakoProperties.Exposed): ExposedStoreConfig = try {
        ExposedStoreConfig(exposed.tablePrefix, exposed.schemaMode, exposed.claimStrategy)
    } catch (e: IllegalArgumentException) {
        reject("store.exposed.table-prefix", exposed.tablePrefix, e.message.orEmpty())
    }

    private fun poll(poll: TravakoProperties.Poll) {
        positive("poll.min-interval", poll.minInterval)
        if (poll.maxInterval < poll.minInterval) {
            reject("poll.max-interval", poll.maxInterval, "must be at least poll.min-interval (${poll.minInterval})")
        }
        poll.batchSize?.let { atLeast("poll.batch-size", it, 1) }
    }

    private fun timings(p: TravakoProperties) {
        positive("heartbeat", p.heartbeat)
        if (p.lease < p.heartbeat.multipliedBy(LEASE_HEARTBEATS)) {
            reject(
                "lease", p.lease,
                "must be at least $LEASE_HEARTBEATS times $PROPERTY_PREFIX.heartbeat (${p.heartbeat}) so that a node " +
                    "can miss two heartbeats before its jobs are taken over",
            )
        }
        notNegative("shutdown-timeout", p.shutdownTimeout)
        notNegative("misfire-threshold", p.misfireThreshold)
    }

    private fun housekeeping(h: TravakoProperties.Housekeeping) {
        positive("housekeeping.interval", h.interval)
        notNegative("housekeeping.retain-done", h.retainDone)
        notNegative("housekeeping.retain-runners", h.retainRunners)
    }

    private fun positive(key: String, value: Duration) {
        if (value.isZero || value.isNegative) reject(key, value, "must be positive")
    }

    private fun notNegative(key: String, value: Duration) {
        if (value.isNegative) reject(key, value, "must not be negative")
    }

    private fun atLeast(key: String, value: Int, minimum: Int) {
        if (value < minimum) reject(key, value, "must be at least $minimum")
    }

    private fun reject(key: String, value: Any?, reason: String): Nothing =
        throw InvalidConfigurationPropertyValueException("$PROPERTY_PREFIX.$key", value, reason)
}
