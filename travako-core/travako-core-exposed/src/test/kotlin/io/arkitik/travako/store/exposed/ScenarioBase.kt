package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.tck.MutableClock
import org.junit.jupiter.api.BeforeEach
import java.time.Duration
import java.time.Instant
import javax.sql.DataSource

/** Adapts a test clock to the store's clock role. */
internal fun MutableClock.asStoreClock() = object : StoreClock {
    override fun now(): Instant = instant()
}

/**
 * The base of the scenario tests, which run unchanged on H2 and on every container database: the subclass names the
 * [target], and every test starts on an empty database with a clock it moves itself.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ScenarioBase(
    protected val target: TestTarget,
) {
    protected val clock = MutableClock()
    protected val create = ExposedStoreConfig(schemaMode = SchemaMode.CREATE)

    @BeforeEach
    fun emptyDatabase() = target.reset()

    /** A store on the test clock, so that due times are the test's; [source] defaults to the target's database. */
    protected fun store(config: ExposedStoreConfig = create, source: DataSource = target.dataSource) =
        ExposedStore(StoreParts(source, config, clock.asStoreClock()))

    /** A store that reads the real database clock, as an application does. */
    protected fun realStore(config: ExposedStoreConfig = create, source: DataSource = target.dataSource) =
        ExposedStore(source, config)

    protected fun job(key: String, handler: String = "h", at: Instant = clock.instant()) =
        NewJob("c", JobSpec(key, handler, Schedule.every(Duration.ofHours(1))), at)

    protected fun request(limit: Int = 10, runner: String = "r1") = ClaimRequest(
        "c", runner, setOf("h"), emptySet(), emptySet(), limit, Duration.ofSeconds(30),
    )
}
