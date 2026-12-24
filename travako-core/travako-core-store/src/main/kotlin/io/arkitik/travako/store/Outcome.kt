package io.arkitik.travako.store

/** How a claimed run ended. `next` is null when there is no further fire. */
public sealed interface Outcome {
    /** A null `next` makes the job DONE. */
    public data class Succeeded(val next: NextFire?) : Outcome

    public data class Failed(val next: NextFire?, val retry: Boolean, val error: String?) : Outcome

    /** The misfire policy SKIP was applied. */
    public data class Skipped(val next: NextFire?) : Outcome

    /** Shutdown before start: back to WAITING, unchanged. */
    public data object Released : Outcome
}
