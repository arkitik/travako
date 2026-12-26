package io.arkitik.travako.liquibase

private const val MAX_BYTES = 65_535
private const val FIRST_PRINTABLE = 0x20

/** Folds the param rows of a job into the flat JSON object of `travako_job.params` (data-model.md `V4Job.params`). */
internal object ParamFolder {
    /** Keys sorted; a NULL value becomes `""`; over 65,535 bytes of UTF-8 is [SkipJob] `PARAMS_TOO_LARGE`. */
    fun fold(params: Map<String, String?>): String {
        val json = params.toSortedMap().entries.joinToString(",", "{", "}") { (key, value) ->
            "${quote(key)}:${quote(value.orEmpty())}"
        }
        if (json.toByteArray(Charsets.UTF_8).size > MAX_BYTES) throw SkipJob(SkipReason.PARAMS_TOO_LARGE, "params")
        return json
    }

    private fun quote(text: String): String = buildString {
        append('"')
        text.forEach { c ->
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c.code < FIRST_PRINTABLE -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}
