package io.arkitik.travako.engine

import java.time.Duration

/** How declared jobs (`.job(spec)`) are synced to the store at `start()`. */
public enum class SyncMode {
    /** Upsert schedule, handler and policies of every declared job. */
    DECLARED_WINS,

    /** Insert a declared job if missing, never touch an existing row. */
    CREATE_ONLY,

    /** No startup sync; jobs are created only through the facade. */
    OFF,
}

private const val DEFAULT_POLL_MIN_MILLIS = 100L
private const val DEFAULT_POLL_MAX_SECONDS = 5L
private const val DEFAULT_HEARTBEAT_SECONDS = 10L
private const val DEFAULT_LEASE_SECONDS = 30L
private const val DEFAULT_HOUSEKEEPING_HOURS = 1L
private const val DEFAULT_RETAIN_DONE_DAYS = 2L

/**
 * Engine timings and policies; the defaults and validation of contracts/engine-builder.md.
 * `pollBatchSize` null means "the number of workers".
 */
public data class EngineConfig(
    val pollMinInterval: Duration = Duration.ofMillis(DEFAULT_POLL_MIN_MILLIS),
    val pollMaxInterval: Duration = Duration.ofSeconds(DEFAULT_POLL_MAX_SECONDS),
    val pollBatchSize: Int? = null,
    val heartbeatInterval: Duration = Duration.ofSeconds(DEFAULT_HEARTBEAT_SECONDS),
    val lease: Duration = Duration.ofSeconds(DEFAULT_LEASE_SECONDS),
    val shutdownTimeout: Duration = Duration.ofSeconds(DEFAULT_LEASE_SECONDS),
    val misfireThreshold: Duration = Duration.ofSeconds(DEFAULT_LEASE_SECONDS),
    val housekeepingInterval: Duration = Duration.ofHours(DEFAULT_HOUSEKEEPING_HOURS),
    val retainDone: Duration = Duration.ofDays(DEFAULT_RETAIN_DONE_DAYS),
    val retainRunners: Duration = Duration.ofDays(1),
    val negativeCache: Duration = Duration.ofMinutes(1),
    val sync: SyncMode = SyncMode.DECLARED_WINS,
) {
    init {
        EngineConfigRules.check(this)
    }

    /** Mutable form for the `config { ... }` block of the builder. */
    public class Builder internal constructor(initial: EngineConfig) {
        public var pollMinInterval: Duration = initial.pollMinInterval
        public var pollMaxInterval: Duration = initial.pollMaxInterval
        public var pollBatchSize: Int? = initial.pollBatchSize
        public var heartbeatInterval: Duration = initial.heartbeatInterval
        public var lease: Duration = initial.lease
        public var shutdownTimeout: Duration = initial.shutdownTimeout
        public var misfireThreshold: Duration = initial.misfireThreshold
        public var housekeepingInterval: Duration = initial.housekeepingInterval
        public var retainDone: Duration = initial.retainDone
        public var retainRunners: Duration = initial.retainRunners
        public var negativeCache: Duration = initial.negativeCache
        public var sync: SyncMode = initial.sync

        internal fun build(): EngineConfig = EngineConfig(
            pollMinInterval, pollMaxInterval, pollBatchSize, heartbeatInterval, lease, shutdownTimeout,
            misfireThreshold, housekeepingInterval, retainDone, retainRunners, negativeCache, sync,
        )
    }
}

private const val LEASE_HEARTBEATS = 3L

internal object EngineConfigRules {
    fun check(config: EngineConfig) {
        positive("poll.minInterval", config.pollMinInterval)
        require(config.pollMaxInterval >= config.pollMinInterval) {
            "poll.maxInterval (${config.pollMaxInterval}) must be at least poll.minInterval (${config.pollMinInterval})"
        }
        require((config.pollBatchSize ?: 1) >= 1) { "poll.batchSize must be at least 1" }
        positive("heartbeat.interval", config.heartbeatInterval)
        require(config.lease >= config.heartbeatInterval.multipliedBy(LEASE_HEARTBEATS)) {
            "lease (${config.lease}) must be at least $LEASE_HEARTBEATS x heartbeat.interval " +
                "(${config.heartbeatInterval})"
        }
        positive("housekeeping.interval", config.housekeepingInterval)
        notNegative("shutdownTimeout", config.shutdownTimeout)
        notNegative("misfireThreshold", config.misfireThreshold)
        notNegative("housekeeping.retainDone", config.retainDone)
        notNegative("housekeeping.retainRunners", config.retainRunners)
        notNegative("classHandlers.negativeCache", config.negativeCache)
    }

    private fun positive(name: String, value: Duration) =
        require(!value.isZero && !value.isNegative) { "$name must be positive but was $value" }

    private fun notNegative(name: String, value: Duration) =
        require(!value.isNegative) { "$name must not be negative but was $value" }
}
