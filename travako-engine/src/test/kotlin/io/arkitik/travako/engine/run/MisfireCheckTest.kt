package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.spec
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class MisfireCheckTest {
    private val kit = StoreKit()
    private val check = MisfireCheck(Duration.ofSeconds(30))

    private fun claimLate(seconds: Long, policy: JobSpec.Misfire) =
        kit.claim(spec().copy(misfire = policy), kit.clock.instant().minusSeconds(seconds))

    @Test
    fun `lateness above the threshold is a misfire and at the threshold is not`() {
        assertTrue(check.isMisfire(claimLate(31, JobSpec.Misfire.FireNow), kit.store))
    }

    @Test
    fun `a claim exactly at the threshold is on time`() {
        assertFalse(check.isMisfire(claimLate(30, JobSpec.Misfire.FireNow), kit.store))
    }

    @Test
    fun `only the skip policy skips a misfire`() {
        assertTrue(check.mustSkip(claimLate(60, JobSpec.Misfire.Skip), kit.store))
    }

    @Test
    fun `fire now never skips`() {
        assertFalse(check.mustSkip(claimLate(60, JobSpec.Misfire.FireNow), kit.store))
    }

    @Test
    fun `an on time claim is never skipped`() {
        assertFalse(check.mustSkip(claimLate(1, JobSpec.Misfire.Skip), kit.store))
    }

    @Test
    fun `a fire that was already started is not a misfire`() {
        val late = claimLate(60, JobSpec.Misfire.Skip)
        val started = late.copy(job = late.job.copy(lastFireAt = late.job.nextFireAt))
        assertFalse(check.mustSkip(started, kit.store))
    }
}
