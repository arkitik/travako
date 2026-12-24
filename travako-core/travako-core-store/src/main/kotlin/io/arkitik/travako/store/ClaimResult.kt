package io.arkitik.travako.store

import java.time.Instant

/** `nextWakeAt` is the earliest future due time seen; it is never later than the true value. */
public data class ClaimResult(val claims: List<Claim>, val nextWakeAt: Instant?)
