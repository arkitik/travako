package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.NewJob
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The params column is a CLOB on some databases (Liquibase creates it as such on H2). With a data source that does
 * not pool, the connection of a claim is really closed when its transaction ends, so the text has to be read before.
 */
internal class UnpooledParamsTest {
    private val db = TestDatabase()
    private val store = db.store().also {
        db.sql("ALTER TABLE travako_job ALTER COLUMN params SET DATA TYPE CLOB")
    }

    private fun withParams(key: String) = NewJob(
        "c", JobSpec(key, "h", Schedule.every(Duration.ofHours(1)), mapOf("a" to "1", "b" to "two")),
        db.clock.instant(),
    )

    @Test
    fun `a claim on an unpooled data source returns the params of a CLOB column`() {
        store.upsertJob(withParams("a"))
        val claim = store.claimDue(db.request()).claims.single()
        assertEquals(mapOf("a" to "1", "b" to "two"), claim.job.spec.params)
    }

    @Test
    fun `a read on an unpooled data source returns the params of a CLOB column`() {
        store.upsertJob(withParams("a"))
        assertEquals(mapOf("a" to "1", "b" to "two"), store.find("c", "a")?.spec?.params)
    }
}
