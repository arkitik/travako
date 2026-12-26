package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.jdbc.Database
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Schema creation by several nodes at once (spec 002 follow-up, decision 5), on every database: the nodes take turns
 * under a database lock, nothing is retried, and a node that cannot get the lock in time fails with a clear message.
 * The two tests that hold the lock on purpose fail when the lock is removed from `SchemaCheck`.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ConcurrentCreateScenarios(target: TestTarget) : ScenarioBase(target) {
    private fun lockOn(): SchemaLock =
        SchemaLock(Transactions(Database.connect(target.dataSource)), schemaLockName(Tables("")))

    /**
     * Oracle serializes only when the test user may execute DBMS_LOCK. The container init grants it, so a failure here
     * is a setup error and fails the test; it is never skipped.
     */
    private fun requireLock() {
        if (target.name != "Oracle") return
        target.sql("BEGIN DBMS_LOCK.SLEEP(0); END;")
    }

    /** Another node that holds the lock until [release] is counted down; returns once it holds it. */
    private fun holdLock(release: CountDownLatch): Thread {
        val held = CountDownLatch(1)
        val holder = thread {
            lockOn().held {
                held.countDown()
                release.await(HOLD_SECONDS, TimeUnit.SECONDS)
            }
        }
        assertTrue(held.await(HOLD_SECONDS, TimeUnit.SECONDS), "the holder did not get the lock")
        return holder
    }

    @Test
    fun `several nodes starting at once on an empty database all succeed and make one schema`() {
        for (round in 1..ROUNDS) {
            target.reset()
            val gate = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(NODES)
            val starts = List(NODES) { node ->
                pool.submit<Unit> { gate.await(); realStore().upsertJob(job("j$node")) }
            }
            gate.countDown()
            val failures = starts.mapNotNull { start ->
                runCatching { start.get(START_SECONDS, TimeUnit.SECONDS) }.exceptionOrNull()
            }
            pool.shutdownNow()
            val problems = failures.map { failure -> failure.toString() }
            assertEquals(emptyList(), problems, "round $round")
            assertEquals(2, target.travakoTables().size)
        }
    }

    @Test
    fun `a start waits while another node holds the schema lock and goes on when it is released`() {
        requireLock()
        val release = CountDownLatch(1)
        val holder = holdLock(release)
        val done = AtomicBoolean(false)
        val starter = thread { realStore().also { done.set(true) } }
        Thread.sleep(WAIT_MILLIS)
        assertFalse(done.get(), "the store started while another node held the schema lock")
        release.countDown()
        starter.join(TimeUnit.SECONDS.toMillis(START_SECONDS))
        holder.join()
        assertTrue(done.get(), "the store did not start after the lock was released")
    }

    @Test
    fun `a node that cannot get the schema lock in time fails with a clear message and creates nothing`() {
        requireLock()
        val release = CountDownLatch(1)
        val holder = holdLock(release)
        val check = SchemaCheck(Transactions(Database.connect(target.dataSource)), Tables(""), Duration.ofSeconds(1))
        val error = assertFailsWith<StoreFailure> { check.apply(SchemaMode.CREATE) }
        release.countDown()
        holder.join()
        assertTrue("schema creation lock" in error.message.orEmpty(), error.message)
        assertEquals(emptyList(), target.travakoTables())
    }

    @Test
    fun `creating twice in turn is harmless`() {
        realStore()
        realStore()
        assertEquals(2, target.travakoTables().size)
    }

    private companion object {
        const val NODES = 4
        const val ROUNDS = 3
        const val START_SECONDS = 60L
        const val HOLD_SECONDS = 30L
        const val WAIT_MILLIS = 700L
    }
}

internal class H2ConcurrentCreateScenarios : ConcurrentCreateScenarios(H2Target())
internal class PostgresConcurrentCreateScenarios : ConcurrentCreateScenarios(POSTGRES)
internal class MysqlConcurrentCreateScenarios : ConcurrentCreateScenarios(MYSQL)
internal class OracleConcurrentCreateScenarios : ConcurrentCreateScenarios(ORACLE)
