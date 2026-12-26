package io.arkitik.travako.store.exposed

/**
 * A database that is already running, named by the environment: `TRAVAKO_TEST_<NAME>_URL`, `_USER` and `_PASSWORD`
 * (and `_ADMIN_PASSWORD` for the administrator, where a test needs one). When the URL is not set there is no external
 * database and the tests start a container as before. Values are only read, never printed.
 */
internal class ExternalDatabase(val url: String, val user: String, val password: String, val adminPassword: String?) {
    companion object {
        /** The settings of [name] (`POSTGRES`, `MYSQL`, `ORACLE`) from [env], or null when its URL is not set. */
        fun of(name: String, env: Map<String, String> = System.getenv()): ExternalDatabase? {
            val prefix = "TRAVAKO_TEST_${name}_"
            val url = env[prefix + "URL"]?.takeIf { it.isNotBlank() } ?: return null
            return ExternalDatabase(
                url = url,
                user = env[prefix + "USER"].orEmpty(),
                password = env[prefix + "PASSWORD"].orEmpty(),
                adminPassword = env[prefix + "ADMIN_PASSWORD"]?.takeIf { it.isNotBlank() },
            )
        }
    }
}
