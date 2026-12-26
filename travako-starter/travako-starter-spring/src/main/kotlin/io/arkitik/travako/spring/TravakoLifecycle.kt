package io.arkitik.travako.spring

import io.arkitik.travako.Travako
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import java.util.concurrent.atomic.AtomicBoolean

/** Starts the engine when the context is ready and closes it, gracefully, when the context stops (FR-001). */
internal class TravakoLifecycle(
    private val travako: Travako,
    private val jobs: JobBeans,
    private val budget: ShutdownBudget,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(TravakoLifecycle::class.java)
    private val running = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)

    // Handlers first, so that the start already has them; running is set before the start so that a start that fails
    // half way is still closed when the context shuts down.
    override fun start() {
        if (stopped.get() && travako !is RestartableTravako) {
            log.warn(
                "The Travako bean {} was closed when the context stopped and an engine cannot start again, so jobs " +
                    "do not run after this start. Let the starter create the engine (it starts a new one), or " +
                    "restart the application.",
                travako.javaClass.name,
            )
            return
        }
        running.set(true)
        (travako as? RestartableTravako)?.reopen()
        jobs.registerIn(travako)
        budget.warnIfTight()
        travako.start()
    }

    // The engine's close is idempotent and returns when running jobs have finished or were handed back. It is
    // permanent, so a start after this stop opens a new engine (`RestartableTravako.reopen`).
    override fun stop() {
        travako.close()
        stopped.set(true)
        running.set(false)
    }

    override fun isRunning(): Boolean = running.get()

    /**
     * Spring starts the phases from the lowest to the highest and stops them from the highest to the lowest. In
     * spring-boot-web-server 4.0.5 the web server's graceful shutdown is at `DEFAULT_PHASE - 1024`
     * (`WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE`) and the web server's start and stop at
     * `DEFAULT_PHASE - 2048`. The engine is lower than both: on stop it closes after the web server has stopped
     * accepting requests and finished draining, and before the connection pool, which is closed afterwards when the
     * beans are destroyed; on start it runs before the web server accepts traffic.
     */
    override fun getPhase(): Int = PHASE

    private companion object {
        // The web server's start/stop phase (spring-boot-web-server 4.0.5) minus a margin.
        const val PHASE = SmartLifecycle.DEFAULT_PHASE - 2048 - 100
    }
}
