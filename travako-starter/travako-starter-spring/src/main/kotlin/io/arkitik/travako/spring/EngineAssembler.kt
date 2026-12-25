package io.arkitik.travako.spring

import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.engine.EngineBuilder
import io.arkitik.travako.engine.EngineConfig
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.TravakoStore
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException

/**
 * Wiring only: turns the settings, the store and the beans of the application into one engine. Handlers are not
 * given here; they are registered when the context is ready (`TravakoLifecycle`), so a job bean can use the facade.
 */
internal class EngineAssembler(private val beans: ListableBeanFactory) {
    fun assemble(properties: TravakoProperties, store: TravakoStore): Travako = try {
        builder(properties, store).build()
    } catch (e: IllegalArgumentException) {
        // PropertyRules covers the engine's own rules; this keeps any other message from losing its setting.
        val reason = e.message.orEmpty()
        throw InvalidConfigurationPropertyValueException(PROPERTY_PREFIX, null, reason).also { it.initCause(e) }
    }

    private fun builder(properties: TravakoProperties, store: TravakoStore): EngineBuilder {
        val builder = TravakoEngine.builder()
            .cluster(requireNotNull(properties.cluster))
            .store(store)
            .workers(properties.workers)
            .config(config(properties))
        properties.runnerId?.let { builder.runnerId(it) }
        SpecBeans(beans).specs().forEach { builder.job(it) }
        beans.getBeanProvider(TravakoListener::class.java).orderedStream().forEach { builder.listener(it) }
        if (properties.classHandlers.enabled) {
            builder.jobFactory(BeanJobFactory(beans, properties.classHandlers.instantiatePackages))
        }
        return builder
    }

    private fun config(p: TravakoProperties) = EngineConfig(
        pollMinInterval = p.poll.minInterval,
        pollMaxInterval = p.poll.maxInterval,
        pollBatchSize = p.poll.batchSize,
        heartbeatInterval = p.heartbeat,
        lease = p.lease,
        shutdownTimeout = p.shutdownTimeout,
        misfireThreshold = p.misfireThreshold,
        housekeepingInterval = p.housekeeping.interval,
        retainDone = p.housekeeping.retainDone,
        retainRunners = p.housekeeping.retainRunners,
        negativeCache = p.classHandlers.negativeCache,
        sync = p.sync,
    )
}
