package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.engine.handler.JobFactory
import io.arkitik.travako.store.TravakoStore
import java.net.InetAddress
import java.time.Clock
import java.util.UUID

private const val DEFAULT_WORKERS = 10
private const val SUFFIX_LENGTH = 6

/** Collects the engine's settings; [build] validates them (contracts/engine-builder.md). */
// Suppressed on purpose: the builder contract has 11 methods, one per setting.
@Suppress("TooManyFunctions")
public class EngineBuilder internal constructor() {
    private var cluster: String? = null
    private var store: TravakoStore? = null
    private var runnerId: String? = null
    private val handlers = linkedMapOf<String, Job>()
    private val jobs = mutableListOf<JobSpec>()
    private var factory: JobFactory? = null
    private val listeners = mutableListOf<TravakoListener>()
    private var workers = DEFAULT_WORKERS
    private var config = EngineConfig()
    private var clock: Clock = Clock.systemUTC()

    public fun cluster(name: String): EngineBuilder = apply { cluster = name }

    public fun store(store: TravakoStore): EngineBuilder = apply { this.store = store }

    public fun runnerId(id: String): EngineBuilder = apply { runnerId = id }

    public fun handler(name: String, job: Job): EngineBuilder = apply { handlers[name] = job }

    public fun job(spec: JobSpec): EngineBuilder = apply { jobs += spec }

    public fun jobFactory(factory: JobFactory): EngineBuilder = apply { this.factory = factory }

    public fun listener(listener: TravakoListener): EngineBuilder = apply { listeners += listener }

    public fun workers(count: Int): EngineBuilder = apply { workers = count }

    public fun config(config: EngineConfig): EngineBuilder = apply { this.config = config }

    public fun config(block: EngineConfig.Builder.() -> Unit): EngineBuilder =
        apply { config = EngineConfig.Builder(config).apply(block).build() }

    /** The clock for node-local timing (the negative handler cache); store decisions use the store's clock. */
    public fun clock(clock: Clock): EngineBuilder = apply { this.clock = clock }

    /** Returns a [Travako] that is not yet started. Throws [IllegalArgumentException] naming the invalid element. */
    public fun build(): Travako {
        val name = requireNotNull(cluster) { "cluster is required" }
        require(name.isNotBlank()) { "cluster must not be blank" }
        val chosenStore = requireNotNull(store) { "store is required" }
        require(workers >= 1) { "workers must be at least 1 but was $workers" }
        val id = runnerId ?: defaultRunnerId()
        require(id.isNotBlank()) { "runnerId must not be blank" }
        val settings = EngineSettings(
            name, id, chosenStore, handlers.toMap(), jobs.toList(), factory,
            listeners.toList(), workers, config, clock,
        )
        return EngineWiring(settings).assemble()
    }

    private fun defaultRunnerId(): String {
        val host = try {
            InetAddress.getLocalHost().hostName
        } catch (_: java.net.UnknownHostException) {
            "node"
        }
        return host + "-" + UUID.randomUUID().toString().take(SUFFIX_LENGTH)
    }
}
