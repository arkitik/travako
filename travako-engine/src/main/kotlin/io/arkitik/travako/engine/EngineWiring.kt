package io.arkitik.travako.engine

import io.arkitik.travako.Travako
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.engine.handler.MissingHandlerCache
import io.arkitik.travako.engine.loop.ExecutorTaskScheduler
import io.arkitik.travako.engine.loop.HandlerSet
import io.arkitik.travako.engine.loop.HeartbeatLoop
import io.arkitik.travako.engine.loop.HeartbeatPorts
import io.arkitik.travako.engine.loop.HeartbeatSettings
import io.arkitik.travako.engine.loop.HousekeepingLoop
import io.arkitik.travako.engine.loop.HousekeepingSettings
import io.arkitik.travako.engine.loop.HousekeepingStores
import io.arkitik.travako.engine.loop.LeaseSweep
import io.arkitik.travako.engine.loop.LeaseWatch
import io.arkitik.travako.engine.loop.LoopScheduler
import io.arkitik.travako.engine.loop.PollLoop
import io.arkitik.travako.engine.loop.PollPorts
import io.arkitik.travako.engine.loop.PollSettings
import io.arkitik.travako.engine.loop.PollWakeup
import io.arkitik.travako.engine.loop.SweepPorts
import io.arkitik.travako.engine.loop.SweepStores
import io.arkitik.travako.engine.run.Completions
import io.arkitik.travako.engine.run.JobRunner
import io.arkitik.travako.engine.run.OutcomeFactory
import io.arkitik.travako.engine.run.RunExecutor
import io.arkitik.travako.engine.run.RunningJobs
import io.arkitik.travako.engine.run.TimeoutWatch
import io.arkitik.travako.engine.run.WorkerPool
import io.arkitik.travako.store.RunnerInfo
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

// One thread per loop (poll, heartbeat, lease sweep, lease watch, housekeeping). A loop runs one tick at a time, so a
// tick stuck in the store blocks only its own thread and cannot starve the heartbeat or the lease watch.
private const val LOOP_THREADS = 5
private const val OVERDUE_LEASES = 2L

/** Builds the object graph of one node from the validated settings. */
internal class EngineWiring(private val settings: EngineSettings) {
    private val store = settings.store
    private val config = settings.config
    private val events = ListenerDispatcher(settings.listeners)
    private val registry = HandlerRegistry().also { r -> settings.handlers.forEach { (n, job) -> r.register(n, job) } }
    private val missing = MissingHandlerCache(settings.clock, config.negativeCache)
    private val resolver = JobResolver(registry, settings.factory, missing)
    private val wakeup = PollWakeup()
    private val running = RunningJobs()
    private val workerExecutor = Executors.newFixedThreadPool(settings.workers, daemonThreads("travako-worker"))
    private val schedulerExecutor = Executors.newScheduledThreadPool(LOOP_THREADS, daemonThreads("travako-loop"))
    // Timeouts get their own thread: a run must be interrupted on time even while the loops wait for the store.
    private val timeoutExecutor = Executors.newSingleThreadScheduledExecutor(daemonThreads("travako-timeout"))
    private val completions = Completions(store, events)
    private val specWriter = SpecWriter(settings.cluster, store, store)
    private val pool = WorkerPool(workerExecutor, settings.workers) { wakeup.wake() }
    private val heartbeatSettings =
        HeartbeatSettings(settings.cluster, settings.runnerId, config.heartbeatInterval, config.lease)
    private val leaseWatch = LeaseWatch({ running.current() }, events, heartbeatSettings)
    private val leaseSweep = LeaseSweep(
        SweepStores(store, store),
        heartbeatSettings,
        SweepPorts({ running.current() }, events) { completions.flush(storeReachable = true) },
    )

    fun assemble(): Travako {
        val admin = JobAdmin(settings.cluster, store, specWriter)
        val runtime = TravakoRuntime(parts())
        return TravakoFacade(admin, registry, runtime, wakeup)
    }

    private fun parts() = RuntimeParts(
        runners = store,
        runner = ::runnerInfo,
        declared = DeclaredJobSync(specWriter, settings.jobs, config.sync),
        loops = LoopScheduler(ExecutorTaskScheduler(schedulerExecutor)),
        poll = pollLoop(),
        background = listOf(heartbeatLoop(), leaseWatch, housekeepingLoop()),
        wakeup = wakeup,
        sweep = leaseSweep,
        pool = pool,
        running = running,
        completions = completions,
        shutdownTimeout = config.shutdownTimeout,
        lease = config.lease,
        executors = listOf(workerExecutor, schedulerExecutor, timeoutExecutor),
        summary = ::summary,
    )

    private fun summary(): String =
        "store ${store.javaClass.simpleName}, handlers ${(registry.names() + resolver.prefixes()).sorted()}, " +
            "${settings.jobs.size} declared jobs, ${settings.workers} workers, " +
            "poll ${config.pollMinInterval}..${config.pollMaxInterval}, " +
            "heartbeat ${config.heartbeatInterval}, lease ${config.lease}"

    private fun pollLoop(): PollLoop {
        val runner = JobRunner(
            completions, resolver, OutcomeFactory(store, config.misfireThreshold),
            RunExecutor(running, events, settings.runnerId, TimeoutWatch(timeoutExecutor)),
        )
        val ports = PollPorts(
            handlers = { HandlerSet(registry.names(), resolver.prefixes(), resolver.excluded()) },
            capacity = pool::freeSlots,
            sink = { claims, sentAt -> claims.forEach { claim -> pool.submit { runner.run(claim, sentAt) } } },
            events = events,
        )
        val poll = PollSettings(
            settings.cluster, settings.runnerId, config.lease, config.pollBatchSize ?: settings.workers,
            config.pollMinInterval, config.pollMaxInterval,
        )
        return PollLoop(store, store, poll, ports)
    }

    private fun heartbeatLoop(): HeartbeatLoop = HeartbeatLoop(
        store, store, heartbeatSettings,
        HeartbeatPorts(::runnerInfo, events, leaseWatch::beatSent, leaseSweep::request),
    )

    private fun housekeepingLoop(): HousekeepingLoop = HousekeepingLoop(
        HousekeepingStores(store, store), store,
        HousekeepingSettings(
            settings.cluster, config.housekeepingInterval, config.retainDone, config.retainRunners,
            config.lease.multipliedBy(OVERDUE_LEASES),
            settings.jobs.map { it.key }.toSet(),
        ),
        events,
    )

    private fun runnerInfo(): RunnerInfo {
        val version = TravakoRuntime::class.java.`package`.implementationVersion ?: "dev"
        return RunnerInfo(settings.cluster, settings.runnerId, hostName(), store.now(), version, config.lease)
    }

    private fun hostName(): String = try {
        InetAddress.getLocalHost().hostName
    } catch (_: java.net.UnknownHostException) {
        "unknown"
    }

    private fun daemonThreads(prefix: String): ThreadFactory {
        val counter = AtomicInteger()
        return ThreadFactory { task -> Thread(task, "$prefix-${counter.incrementAndGet()}").apply { isDaemon = true } }
    }
}
