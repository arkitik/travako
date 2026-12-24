package io.arkitik.travako

import java.time.Duration

private val DEFAULT_BACKOFF: Duration = Duration.ofSeconds(30)

/** A validated job definition (data-model.md JobSpec). Invalid input raises [InvalidJobSpec]. */
public data class JobSpec(
    val key: String,
    val handler: String,
    val schedule: Schedule,
    val params: Map<String, String> = emptyMap(),
    val misfire: Misfire = Misfire.FireNow,
    val maxAttempts: Int = 1,
    val backoff: Duration = DEFAULT_BACKOFF,
    val timeout: Duration? = null,
) {
    init {
        requireName("key", key)
        requireName("handler", handler)
        if (params.keys.any { it.isBlank() }) invalid("params", "keys must not be blank")
        if (maxAttempts < 1) invalid("maxAttempts", "must be at least 1 but was $maxAttempts")
        requireNotNegative("backoff", backoff)
        timeout?.let { requirePositive("timeout", it) }
    }

    /** What to do with a fire that was missed while no node ran the job. */
    public sealed interface Misfire {
        public data object FireNow : Misfire

        public data object Skip : Misfire
    }

    /** Fluent builder; key and handler are checked at creation, the schedule in [build]. */
    public class Builder(private val key: String, private val handler: String) {
        private var schedule: Schedule? = null
        private var params: Map<String, String> = emptyMap()
        private var misfire: Misfire = Misfire.FireNow
        private var maxAttempts: Int = 1
        private var backoff: Duration = DEFAULT_BACKOFF
        private var timeout: Duration? = null

        init {
            requireName("key", key)
            requireName("handler", handler)
        }

        public fun schedule(schedule: Schedule): Builder = apply { this.schedule = schedule }

        public fun params(params: Map<String, String>): Builder = apply { this.params = params.toMap() }

        public fun params(vararg params: Pair<String, String>): Builder = params(params.toMap())

        public fun param(name: String, value: String): Builder = params(this.params + (name to value))

        public fun misfire(misfire: Misfire): Builder = apply { this.misfire = misfire }

        public fun maxAttempts(maxAttempts: Int): Builder = apply { this.maxAttempts = maxAttempts }

        public fun backoff(backoff: Duration): Builder = apply { this.backoff = backoff }

        public fun timeout(timeout: Duration?): Builder = apply { this.timeout = timeout }

        public fun build(): JobSpec {
            val schedule = schedule ?: invalid("schedule", "is required")
            return JobSpec(key, handler, schedule, params, misfire, maxAttempts, backoff, timeout)
        }
    }

    public companion object {
        @JvmStatic
        public fun builder(key: String, handler: String): Builder = Builder(key, handler)

        /** The handler becomes `class:<FQCN of jobClass>`, resolved on each node by its job factory. */
        @JvmStatic
        public fun forClass(key: String, jobClass: Class<out Job>): Builder = Builder(key, "class:" + jobClass.name)
    }
}
