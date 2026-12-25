package io.arkitik.travako.spring

import io.arkitik.travako.engine.SyncMode
import io.arkitik.travako.store.exposed.ClaimStrategy
import io.arkitik.travako.store.exposed.SchemaMode
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** The prefix of every Travako setting. */
public const val PROPERTY_PREFIX: String = "arkitik.travako"

private const val DEFAULT_WORKERS = 10
private const val POLL_MIN_MILLIS = 100L
private const val POLL_MAX_SECONDS = 5L
private const val HEARTBEAT_SECONDS = 10L
private const val THIRTY_SECONDS = 30L
private const val HOUSEKEEPING_HOURS = 1L
private const val RETAIN_DONE_DAYS = 2L

/**
 * The settings under `arkitik.travako` with their defaults (design 10); only [cluster] is required. The values are
 * checked at startup by the starter (`PropertyRules`), and an invalid one fails the application with a message that
 * names the key.
 */
@ConfigurationProperties(PROPERTY_PREFIX)
public data class TravakoProperties(
    val cluster: String? = null,
    val runnerId: String? = null,
    val workers: Int = DEFAULT_WORKERS,
    val poll: Poll = Poll(),
    val heartbeat: Duration = Duration.ofSeconds(HEARTBEAT_SECONDS),
    val lease: Duration = Duration.ofSeconds(THIRTY_SECONDS),
    val shutdownTimeout: Duration = Duration.ofSeconds(THIRTY_SECONDS),
    val misfireThreshold: Duration = Duration.ofSeconds(THIRTY_SECONDS),
    val sync: SyncMode = SyncMode.DECLARED_WINS,
    val classHandlers: ClassHandlers = ClassHandlers(),
    val housekeeping: Housekeeping = Housekeeping(),
    val store: Store = Store(),
    val metrics: Metrics = Metrics(),
) {
    /** `poll.*`; a null [batchSize] means "the number of workers". */
    public data class Poll(
        val minInterval: Duration = Duration.ofMillis(POLL_MIN_MILLIS),
        val maxInterval: Duration = Duration.ofSeconds(POLL_MAX_SECONDS),
        val batchSize: Int? = null,
    )

    /** `class-handlers.*`: handlers named `class:<FQCN>`. */
    public data class ClassHandlers(
        val enabled: Boolean = true,
        val instantiatePackages: List<String> = emptyList(),
        val negativeCache: Duration = Duration.ofMinutes(1),
    )

    /** `housekeeping.*`: how often old rows are purged and how long they are kept. */
    public data class Housekeeping(
        val interval: Duration = Duration.ofHours(HOUSEKEEPING_HOURS),
        val retainDone: Duration = Duration.ofDays(RETAIN_DONE_DAYS),
        val retainRunners: Duration = Duration.ofDays(1),
    )

    /** `store.*`: only the default store has settings. */
    public data class Store(val exposed: Exposed = Exposed())

    /**
     * `store.exposed.*`. A dedicated pool is configured under `store.exposed.datasource.*` (Spring's own
     * `DataSourceProperties`); [dataSourceBean] names one of several application data sources.
     */
    public data class Exposed(
        val tablePrefix: String = "",
        val schemaMode: SchemaMode = SchemaMode.NONE,
        val claimStrategy: ClaimStrategy = ClaimStrategy.PORTABLE,
        val dataSourceBean: String? = null,
    )

    /** `metrics.*`: only has an effect when Micrometer is on the classpath. */
    public data class Metrics(val enabled: Boolean = true)
}
