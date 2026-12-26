package io.arkitik.travako.store.tck

import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.TravakoStore
import java.util.concurrent.ConcurrentHashMap

/** A store with a deliberately broken claim: a job already won by one runner is handed to the next runner as well. */
internal class FaultyClaimStore(private val real: TravakoStore) : TravakoStore by real {
    private val wonBy = ConcurrentHashMap<Claim, String>()

    override fun claimDue(request: ClaimRequest): ClaimResult {
        val result = real.claimDue(request)
        val stolen = wonBy.filterValues { it != request.runnerId }.keys.toList()
        stolen.forEach { wonBy.remove(it) }
        result.claims.forEach { wonBy[it] = request.runnerId }
        return result.copy(claims = result.claims + stolen)
    }
}
