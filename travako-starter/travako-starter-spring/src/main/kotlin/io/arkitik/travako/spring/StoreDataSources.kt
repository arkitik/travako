package io.arkitik.travako.spring

import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties
import org.springframework.core.env.Environment
import javax.sql.DataSource

private const val DEDICATED = "$PROPERTY_PREFIX.store.exposed.datasource"
private const val BEAN_KEY = "$PROPERTY_PREFIX.store.exposed.data-source-bean"

/** The data source of the default store and, when the starter made it, the pool to close with the store. */
internal data class StoreSource(val dataSource: DataSource, val ownedPool: AutoCloseable?)

/**
 * Chooses the data source of the default store (research R6): a dedicated pool when `store.exposed.datasource.url` is
 * set, else the bean that `store.exposed.data-source-bean` names, else the one (or primary) data source of the
 * application. Anything else fails with a message that says what to set.
 */
internal class StoreDataSources(private val beans: ListableBeanFactory, private val environment: Environment) {
    fun choose(exposed: TravakoProperties.Exposed): StoreSource {
        dedicated()?.let { return StoreSource(it, it as? AutoCloseable) }
        exposed.dataSourceBean?.let { return StoreSource(named(it), null) }
        return StoreSource(application(), null)
    }

    private fun dedicated(): DataSource? {
        val properties = Binder.get(environment).bind(DEDICATED, DataSourceProperties::class.java).orElse(null)
            ?: return null
        return if (properties.url.isNullOrBlank()) null else properties.initializeDataSourceBuilder().build()
    }

    private fun named(name: String): DataSource = try {
        beans.getBean(name, DataSource::class.java)
    } catch (_: NoSuchBeanDefinitionException) {
        throw InvalidConfigurationPropertyValueException(BEAN_KEY, name, "no DataSource bean has this name")
    }

    private fun application(): DataSource {
        val names = beans.getBeanNamesForType(DataSource::class.java).toList()
        return beans.getBeanProvider(DataSource::class.java).getIfUnique()
            ?: throw InvalidConfigurationPropertyValueException(BEAN_KEY, null, noneChosen(names))
    }

    private fun noneChosen(names: List<String>): String = if (names.isEmpty()) {
        "the default store needs a DataSource: add one, set $DEDICATED.url for a dedicated pool, or define your " +
            "own TravakoStore bean"
    } else {
        "there are several DataSource beans $names and none is primary: set this property to one of them, mark " +
            "one @Primary, or set $DEDICATED.url"
    }
}
