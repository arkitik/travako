package io.arkitik.travako.store.exposed

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

internal class JobUpsertsTest {
    private val db = TestDatabase()
    private val store = db.store()

    @Test
    fun `eight callers creating the same key give one job and no error`() {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(CALLERS)
        val created = (1..CALLERS).map {
            pool.submit<Boolean> {
                start.await()
                store.upsertJob(db.job("same")).created
            }
        }
        start.countDown()
        val results = created.map { it.get(1, TimeUnit.MINUTES) }
        pool.shutdownNow()
        assertEquals(1, results.count { it })
        assertEquals("1", db.scalar("SELECT COUNT(*) FROM travako_job"))
    }

    private companion object {
        const val CALLERS = 8
    }
}
