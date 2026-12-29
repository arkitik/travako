package io.arkitik.travako.store

/** Execution, used by the poll loop and the workers. */
public interface ClaimStore {
    /** Atomically claims due jobs; for one job version at most one caller wins. */
    public fun claimDue(request: ClaimRequest): ClaimResult

    /**
     * Applies only while the row is RUNNING with the claim's owner and version and is the claimed row (same
     * `createdAt`, so not a job deleted and created again under the key); otherwise changes nothing, returns false.
     */
    public fun complete(claim: Claim, outcome: Outcome): Boolean
}
