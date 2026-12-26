package io.arkitik.travako.spring

import io.arkitik.travako.store.exposed.ExposedStoreConfig
import io.arkitik.travako.store.exposed.SchemaMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A store that cannot start must not leave the pool that was made for it open. */
internal class OwnedStoreTest {
    private class Pool : AutoCloseable {
        var closed = 0

        override fun close() {
            closed++
        }
    }

    @Test
    fun `a failed store open closes the pool made for it and rethrows`() {
        val pool = Pool()
        val source = StoreSource(h2Source("jdbc:h2:mem:owned-empty;DB_CLOSE_DELAY=-1"), pool)
        assertFailsWith<Exception> { openStore(source, ExposedStoreConfig(schemaMode = SchemaMode.VALIDATE)) }
        assertEquals(1, pool.closed)
    }

    @Test
    fun `an opened store keeps the pool open until it is closed`() {
        val pool = Pool()
        val source = StoreSource(h2Source("jdbc:h2:mem:owned-ok;DB_CLOSE_DELAY=-1"), pool)
        val store = openStore(source, ExposedStoreConfig(schemaMode = SchemaMode.CREATE))
        assertEquals(0, pool.closed)
        assertTrue(store is AutoCloseable)
        (store as AutoCloseable).close()
        assertEquals(1, pool.closed)
    }
}
