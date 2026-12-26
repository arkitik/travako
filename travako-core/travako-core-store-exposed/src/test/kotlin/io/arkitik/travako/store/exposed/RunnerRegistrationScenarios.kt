package io.arkitik.travako.store.exposed

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.store.RunnerInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Two nodes registering one runner id, with the second node placed exactly between the first one's read and write. */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class RunnerRegistrationScenarios(target: TestTarget) : ScenarioBase(target) {
    private val hooked by lazy { HookedDataSource(target.dataSource) }
    private val node by lazy { store(source = hooked) }
    private val other by lazy { store() }

    private fun info(host: String, id: String = "same") = RunnerInfo("c", id, host, clock.instant(), "1")

    @Test
    fun `a node that registers an id another node took meanwhile gets a duplicate error and does not overwrite it`() {
        node
        other
        hooked.before({ sql -> sql.lowercase().let { it.startsWith("update") && "travako_runner" in it } }) {
            other.registerRunner(info("host-b"))
        }
        assertFailsWith<DuplicateRunnerId> { node.registerRunner(info("host-a")) }
        assertEquals("host-b", target.scalar("SELECT host FROM travako_runner WHERE runner_id = 'same'"))
    }

    @Test
    fun `two nodes registering one new runner id at once get a duplicate error, not a database error`() {
        val pool = Executors.newFixedThreadPool(2)
        repeat(ROUNDS) { round ->
            val start = CountDownLatch(1)
            val results = listOf("host-a", "host-b").map { host ->
                pool.submit<Throwable?> {
                    start.await()
                    runCatching { other.registerRunner(info(host, "same$round")) }.exceptionOrNull()
                }
            }
            start.countDown()
            val failures = results.map { it.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            assertEquals(1, failures.count { it == null }, "one node registers: $failures")
            assertTrue(failures.filterNotNull().all { it is DuplicateRunnerId }, "$failures")
        }
        pool.shutdown()
    }

    private companion object {
        const val ROUNDS = 10
        const val TIMEOUT_SECONDS = 30L
    }
}

internal class H2RunnerRegistrationScenarios : RunnerRegistrationScenarios(H2Target())
internal class PostgresRunnerRegistrationScenarios : RunnerRegistrationScenarios(POSTGRES)
internal class MysqlRunnerRegistrationScenarios : RunnerRegistrationScenarios(MYSQL)
internal class OracleRunnerRegistrationScenarios : RunnerRegistrationScenarios(ORACLE)
