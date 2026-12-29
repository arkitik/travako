package io.arkitik.travako.store

/** How a claimed run ended. `next` is null when there is no further fire. */
public sealed interface Outcome {
    /** A null `next` makes the job DONE. */
    public data class Succeeded(val next: NextFire?) : Outcome

    public data class Failed(val next: NextFire?, val retry: Boolean, val error: String?) : Outcome

    /** The misfire policy SKIP was applied. */
    public data class Skipped(val next: NextFire?) : Outcome

    /** Handed back before the handler ran (no handler on this node): back to WAITING, unchanged. */
    public data object Released : Outcome

    /**
     * The run was cut short (shutdown or a lost lease) and must run again: back to WAITING, keeping the next fire and
     * the attempt. On a first try (`attempt` 0) `lastFireAt` takes the value of `nextFireAt`, which records that the
     * fire was started, so the misfire policy does not apply to it. The reclaim and runner release do the same; they
     * cannot tell whether the handler was called, so for them a claimed fire counts as started.
     */
    public data object Interrupted : Outcome
}
