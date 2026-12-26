package io.arkitik.travako.liquibase

private val UNSUPPORTED_CRON = Regex("""(?i)@.*|L(-\d+)?|LW|\d+W|\d+L|[A-Z0-9]+#\d+""")
private val SPACES = Regex("\\s+")
private val JDK_PROXY = Regex("""(^|\.)[$]Proxy\d+$""")

/** What the migration tells the operator about one converted job (a `WARN note=` line of the report). */
internal object ConversionNotes {
    const val CRON_NOTE = "cron syntax not supported by the v4 parser"
    const val WEEKDAY_NOTE = "weekday field written as the days Spring runs on (v4 reads ranges and steps " +
        "differently; the days are those v3 ran on, so 7-7, 7-SUN and SUN-SUN stay every day)"
    const val PROXY_NOTE = "the v3 class is a JDK proxy, which no v4 node can create: set the handler by hand"
    const val PROXY_SUFFIX = "$$"

    /** The class name of the bean, without the suffix a CGLIB or ByteBuddy proxy adds (`Report$$SpringCGLIB$$0`). */
    fun handlerClass(stored: String): String = stored.substringBefore(PROXY_SUFFIX)

    fun of(job: V3Job, schedule: V4Schedule): String? {
        val notes = listOfNotNull(
            CRON_NOTE.takeIf { schedule.type == "CRON" && unsupported(schedule.expr) },
            WEEKDAY_NOTE.takeIf { schedule.type == "CRON" && schedule.expr != job.trigger },
            PROXY_NOTE.takeIf { JDK_PROXY.containsMatchIn(job.className) },
        )
        return notes.joinToString("; ").ifEmpty { null }
    }

    private fun unsupported(expr: String): Boolean =
        expr.trim().split(SPACES).any { token -> token.split(',').any { UNSUPPORTED_CRON.matches(it) } }
}
