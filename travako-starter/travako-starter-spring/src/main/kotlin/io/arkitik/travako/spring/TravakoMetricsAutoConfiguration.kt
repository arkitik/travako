package io.arkitik.travako.spring

import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean

/**
 * The metrics of the starter (FR-010). The class is only loaded when Micrometer is on the classpath (the condition
 * names the class as text), so an application without it starts normally (SC-005). The listener is registered with
 * the engine this starter builds; an application that supplies its own [io.arkitik.travako.Travako] adds its own
 * listeners to it.
 */
@AutoConfiguration(before = [TravakoAutoConfiguration::class])
@ConditionalOnClass(name = ["io.micrometer.core.instrument.MeterRegistry"])
@ConditionalOnProperty(
    prefix = "$PROPERTY_PREFIX.metrics", name = ["enabled"], havingValue = "true", matchIfMissing = true,
)
@EnableConfigurationProperties(TravakoProperties::class)
public class TravakoMetricsAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(name = ["travakoMetrics"])
    public fun travakoMetrics(
        registry: ObjectProvider<MeterRegistry>,
        travako: ObjectProvider<Travako>,
        properties: TravakoProperties,
    ): TravakoListener = TravakoMetrics(registry, travako, properties.misfireThreshold)
}
