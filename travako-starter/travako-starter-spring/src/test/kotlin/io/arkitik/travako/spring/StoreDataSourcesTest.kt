package io.arkitik.travako.spring

import com.zaxxer.hikari.HikariDataSource
import org.h2.jdbcx.JdbcDataSource
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Research R6: which data source the default store uses, and what each failure says. */
internal class StoreDataSourcesTest {
    private val beans = DefaultListableBeanFactory()
    private val settings = linkedMapOf<String, Any>()
    private val exposed = TravakoProperties.Exposed()

    private fun choose(exposed: TravakoProperties.Exposed = this.exposed): StoreSource {
        val environment = StandardEnvironment().apply { propertySources.addFirst(MapPropertySource("t", settings)) }
        return StoreDataSources(beans, environment).choose(exposed)
    }

    private fun h2(name: String): DataSource = h2Source("jdbc:h2:mem:$name")

    @Test
    fun `the only data source of the application is used and is not owned`() {
        val only = h2("only")
        beans.registerSingleton("db", only)
        val source = choose()
        assertSame(only, source.dataSource)
        assertNull(source.ownedPool)
    }

    @Test
    fun `a primary data source wins among several`() {
        beans.registerSingleton("a", h2("a"))
        beans.registerBeanDefinition(
            "b",
            RootBeanDefinition(JdbcDataSource::class.java).apply { isPrimary = true },
        )
        assertTrue(choose().dataSource is JdbcDataSource)
        assertSame(beans.getBean("b"), choose().dataSource)
    }

    @Test
    fun `several data sources and no choice fail and name the setting and the beans`() {
        beans.registerSingleton("a", h2("a"))
        beans.registerSingleton("b", h2("b"))
        val failure = assertFailsWith<InvalidConfigurationPropertyValueException> { choose() }
        assertEquals("arkitik.travako.store.exposed.data-source-bean", failure.name)
        assertTrue(failure.reason.orEmpty().contains("a") && failure.reason.orEmpty().contains("b"), failure.reason)
    }

    @Test
    fun `the data-source-bean setting selects one of several`() {
        val wanted = h2("wanted")
        beans.registerSingleton("a", h2("a"))
        beans.registerSingleton("billing", wanted)
        assertSame(wanted, choose(TravakoProperties.Exposed(dataSourceBean = "billing")).dataSource)
    }

    @Test
    fun `a data-source-bean that does not exist fails and names the setting and the value`() {
        beans.registerSingleton("a", h2("a"))
        val failure = assertFailsWith<InvalidConfigurationPropertyValueException> {
            choose(TravakoProperties.Exposed(dataSourceBean = "nope"))
        }
        assertEquals("arkitik.travako.store.exposed.data-source-bean", failure.name)
        assertEquals("nope", failure.value)
    }

    @Test
    fun `no data source at all fails and says what to do`() {
        val failure = assertFailsWith<InvalidConfigurationPropertyValueException> { choose() }
        assertTrue(failure.reason.orEmpty().contains("needs a DataSource"), failure.reason)
        assertTrue(failure.reason.orEmpty().contains("datasource.url"), failure.reason)
    }

    @Test
    fun `a dedicated url makes a pool of its own that the starter owns, even when the application has a data source`() {
        beans.registerSingleton("app", h2("app"))
        settings["arkitik.travako.store.exposed.datasource.url"] = "jdbc:h2:mem:dedicated;DB_CLOSE_DELAY=-1"
        val source = choose()
        val pool = source.dataSource as HikariDataSource
        assertNotNull(source.ownedPool)
        assertTrue(!pool.isClosed)
        source.ownedPool.close()
        assertTrue(pool.isClosed)
    }
}
