package io.arkitik.travako.spring

import io.arkitik.travako.Travako
import io.arkitik.travako.store.TravakoStore
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.SmartLifecycle
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment

/**
 * Builds the engine over the store, hands out the facade (FR-008) and starts and stops it with the context (FR-001);
 * after a stop of the context its next start builds a fresh engine (see [RestartableTravako]).
 * The facade is closed once by the lifecycle; Spring's own `close` at destruction is a no-op after that and the safety
 * net when the context fails before it was started. An application's own [Travako] bean replaces the one built here
 * (it is then started and stopped by the same lifecycle); an own bean named `travakoLifecycle` takes over the start
 * and stop as well.
 */
@AutoConfiguration(after = [TravakoStoreAutoConfiguration::class])
@EnableConfigurationProperties(TravakoProperties::class)
public class TravakoAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(Travako::class)
    public fun travako(properties: TravakoProperties, store: TravakoStore, beans: ListableBeanFactory): Travako =
        PropertyRules.validate(properties).let { valid ->
            RestartableTravako { EngineAssembler(beans).assemble(valid, store) }
        }

    @Bean
    @ConditionalOnMissingBean(name = ["travakoLifecycle"])
    public fun travakoLifecycle(
        travako: Travako,
        properties: TravakoProperties,
        beans: ListableBeanFactory,
        environment: Environment,
    ): SmartLifecycle = TravakoLifecycle(
        travako, JobBeans(beans), ShutdownBudget(environment, properties.shutdownTimeout),
    )
}
