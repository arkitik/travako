package io.arkitik.travako.spring

import io.arkitik.travako.store.TravakoStore
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment

/**
 * The default database store (FR-003). It is not created when the application defines its own [TravakoStore] bean.
 * A dedicated pool made here is closed with the store; the application's own data source never is.
 */
@AutoConfiguration(afterName = ["org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"])
@EnableConfigurationProperties(TravakoProperties::class)
public class TravakoStoreAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(TravakoStore::class)
    public fun travakoStore(
        properties: TravakoProperties,
        beans: ListableBeanFactory,
        environment: Environment,
    ): TravakoStore {
        val exposed = PropertyRules.validate(properties).store.exposed
        val config = PropertyRules.storeConfig(exposed)
        val source = StoreDataSources(beans, environment).choose(exposed)
        return openStore(source, config)
    }
}
