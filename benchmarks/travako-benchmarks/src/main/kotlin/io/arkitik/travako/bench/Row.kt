package io.arkitik.travako.bench

/** One line of the result: what was measured, the number, the design target and whether it is within it. */
public data class Row(val measure: String, val measured: String, val target: String, val within: Boolean?) {
    public fun line(): String {
        val verdict = when (within) {
            true -> "within"
            false -> "MISSED"
            null -> "informational"
        }
        return "| $measure | $measured | $target | $verdict |"
    }
}
