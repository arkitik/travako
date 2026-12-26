package io.arkitik.travako.spring

import com.zaxxer.hikari.HikariDataSource
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.function.Supplier
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** FR-003 and US3 scenario 3: the default store on the application's data source, or the application's own store. */
internal class TravakoStoreAutoConfigurationTest {
    private val url = "jdbc:h2:mem:store-${UUID.randomUUID()};DB_CLOSE_DELAY=-1"

    private fun withDatabase(): ApplicationContextRunner =
        runner().withBean(DataSource::class.java, Supplier { h2Source(url) })
            .withPropertyValues("arkitik.travako.store.exposed.schema-mode=create")

    private fun count(table: String): Int = h2Source(url).connection.use { c ->
        val sql = "SELECT COUNT(*) FROM $table"
        c.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }
    }

    @Test
    fun `the default store uses the application's data source with the table prefix and schema mode of the settings`() {
        withDatabase().withPropertyValues("arkitik.travako.store.exposed.table-prefix=app_").run { ctx ->
            assertNull(ctx.startupFailure)
            val store = ctx.getBean(TravakoStore::class.java)
            val spec = JobSpec("k", "h", Schedule.every(Duration.ofHours(1)))
            store.upsertJob(NewJob("c", spec, Instant.now().plusSeconds(3600)))
            assertEquals(1, count("app_travako_job"))
        }
    }

    @Test
    fun `an application store bean replaces the default one and no data source is needed`() {
        val own = InMemoryStore()
        runner().withBean(TravakoStore::class.java, Supplier { own }).run { ctx ->
            assertNull(ctx.startupFailure)
            assertSame(own, ctx.getBean(TravakoStore::class.java))
            assertEquals(1, ctx.getBeansOfType(TravakoStore::class.java).size)
        }
    }

    @Test
    fun `a bad table prefix fails the start and names the setting`() {
        withDatabase().withPropertyValues("arkitik.travako.store.exposed.table-prefix=1bad").run { ctx ->
            val failure = causeOf<InvalidConfigurationPropertyValueException>(ctx.startupFailure)
            assertNotNull(failure, messages(ctx.startupFailure))
            assertEquals("arkitik.travako.store.exposed.table-prefix", failure.name)
        }
    }

    @Test
    fun `without a data source and without a store the start fails and says what to add`() {
        runner().run { ctx ->
            assertTrue(messages(ctx.startupFailure).contains("needs a DataSource"), messages(ctx.startupFailure))
        }
    }

    @Test
    fun `a dedicated pool configured under store exposed datasource is used and closed with the context`() {
        val dedicated = "jdbc:h2:mem:dedicated-${UUID.randomUUID()};DB_CLOSE_DELAY=-1"
        val pools = mutableListOf<HikariDataSource>()
        runner().withPropertyValues(
            "arkitik.travako.store.exposed.datasource.url=$dedicated",
            "arkitik.travako.store.exposed.schema-mode=create",
        ).run { ctx ->
            assertNull(ctx.startupFailure)
            val pool = (ctx.getBean(TravakoStore::class.java) as OwnedStore).pool as HikariDataSource
            pools += pool
            assertTrue(!pool.isClosed)
        }
        assertTrue(pools.single().isClosed, "the dedicated pool is closed with the context")
    }
}
