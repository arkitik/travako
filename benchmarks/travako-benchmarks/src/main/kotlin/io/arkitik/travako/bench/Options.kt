package io.arkitik.travako.bench

private const val DEFAULT_NODES = 3
private const val DEFAULT_SECONDS = 60
private const val DEFAULT_RUNS = 20
private val DATABASES = listOf("h2", "postgres")

/** The command line: `<scenario> --db h2|postgres [--url u] [--user u] [--nodes n] [--seconds s] [--runs r]`. */
public data class Options(
    val scenario: String,
    val db: String,
    val url: String?,
    val user: String?,
    val nodes: Int,
    val seconds: Int,
    val runs: Int,
) {
    public companion object {
        /** The password is never an argument: it is read from `TRAVAKO_BENCH_DB_PASSWORD`. */
        public fun parse(args: Array<String>): Options {
            require(args.isNotEmpty()) { USAGE }
            val flags = args.drop(1).chunked(2).associate { it[0] to it.getOrElse(1) { "" } }
            val db = flags["--db"] ?: "h2"
            require(db in DATABASES) { "unknown --db '$db' (one of ${DATABASES.joinToString()}); $USAGE" }
            return Options(
                scenario = args[0],
                db = db,
                url = flags["--url"],
                user = flags["--user"],
                nodes = flags["--nodes"]?.toInt() ?: DEFAULT_NODES,
                seconds = flags["--seconds"]?.toInt() ?: DEFAULT_SECONDS,
                runs = flags["--runs"]?.toInt() ?: DEFAULT_RUNS,
            )
        }

        public const val USAGE: String = "usage: <idle|fire|latency|recovery|all|node> --db h2|postgres " +
            "[--url jdbc-url] [--user name] [--nodes 3] [--seconds 60] [--runs 20]; " +
            "password in TRAVAKO_BENCH_DB_PASSWORD"
    }
}
