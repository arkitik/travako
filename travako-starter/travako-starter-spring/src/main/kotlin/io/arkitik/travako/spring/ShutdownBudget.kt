package io.arkitik.travako.spring

import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.core.env.Environment
import java.time.Duration

private const val SPRING_PHASE_TIMEOUT = "spring.lifecycle.timeout-per-shutdown-phase"
private val SPRING_DEFAULT: Duration = Duration.ofSeconds(30)

/**
 * Spring gives the scheduler's shutdown phase `spring.lifecycle.timeout-per-shutdown-phase` (30 s by default) before
 * it goes on and may close the data source. A `shutdown-timeout` that is longer can outlive that, so it is warned
 * about at start, naming both settings. The defaults of both are 30 s and do not warn.
 */
internal class ShutdownBudget(private val environment: Environment, private val shutdownTimeout: Duration) {
    /** True when the scheduler's shutdown wait is longer than the time Spring gives the shutdown phase. */
    fun isTight(): Boolean = shutdownTimeout > springPhaseTimeout()

    fun warnIfTight() {
        if (isTight()) {
            LoggerFactory.getLogger(ShutdownBudget::class.java).warn(
                "$PROPERTY_PREFIX.shutdown-timeout ({}) is longer than $SPRING_PHASE_TIMEOUT ({}): Spring " +
                    "may go on and close the data source while running jobs are still being handed back; raise " +
                    "the Spring timeout or lower the Travako one",
                shutdownTimeout, springPhaseTimeout(),
            )
        }
    }

    private fun springPhaseTimeout(): Duration {
        val bound = Binder.get(environment).bind(SPRING_PHASE_TIMEOUT, Duration::class.java)
        return bound.orElse(SPRING_DEFAULT) ?: SPRING_DEFAULT
    }
}
