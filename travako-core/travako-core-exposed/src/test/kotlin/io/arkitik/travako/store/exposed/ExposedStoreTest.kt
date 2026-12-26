package io.arkitik.travako.store.exposed

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertTrue

internal class ExposedStoreTest {
    private val db = TestDatabase()

    @Test
    fun `the public constructor reads the database clock, not the test clock`() {
        val store = ExposedStore(db.dataSource, ExposedStoreConfig(schemaMode = SchemaMode.CREATE))
        val skew = Duration.between(Instant.now(), store.now()).abs()
        assertTrue(skew < Duration.ofSeconds(30), "database time is $skew away from this machine")
    }

    @Test
    fun `one store object serves every role`() {
        val store = db.store()
        assertTrue(store.upsertJob(db.job("a")).created)
        assertTrue(store.claimDue(db.request()).claims.isNotEmpty())
        store.heartbeat("c", "r1", db.clock.instant().plusSeconds(30))
    }
}
