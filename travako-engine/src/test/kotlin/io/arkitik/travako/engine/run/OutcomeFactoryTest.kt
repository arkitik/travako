package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class OutcomeFactoryTest {
    private val kit = StoreKit()
    private val factory = OutcomeFactory(kit.store, Duration.ofSeconds(30))
    private val retrying = JobSpec("k", "h", EVERY_MINUTE, maxAttempts = 3, backoff = Duration.ofSeconds(10))

    @Test
    fun `success carries the next fire`() {
        val claim = kit.claim()
        val expected = NextFire(claim.scheduledAt.plus(Duration.ofMinutes(1)))
        assertEquals(Outcome.Succeeded(expected), factory.of(claim, null, kit.store))
    }

    @Test
    fun `a once job succeeds without a next fire`() {
        val claim = kit.claim(specOf(Schedule.once(kit.clock.instant())))
        assertEquals(Outcome.Succeeded(null), factory.of(claim, null, kit.store))
    }

    @Test
    fun `a failure with attempts left retries after backoff times the attempt`() {
        val claim = kit.claim(retrying)
        val first = factory.of(claim, IllegalStateException("boom"), kit.store) as Outcome.Failed
        assertEquals(true, first.retry)
        assertEquals(kit.clock.instant().plusSeconds(10), first.next?.at)
        assertEquals("java.lang.IllegalStateException: boom", first.error)
    }

    @Test
    fun `the last failed attempt moves a recurring job on and fails a once job`() {
        val claim = kit.claim(retrying.copy(maxAttempts = 1))
        val last = factory.of(claim, IllegalStateException(), kit.store) as Outcome.Failed
        assertEquals(false, last.retry)
        assertEquals(claim.scheduledAt.plus(Duration.ofMinutes(1)), last.next?.at)
        val once = kit.claim(specOf(Schedule.once(kit.clock.instant()), "other"))
        assertNull((factory.of(once, RuntimeException(), kit.store) as Outcome.Failed).next)
    }

    @Test
    fun `a late claim is skipped only under the skip policy`() {
        val skip = kit.claim(spec().copy(misfire = JobSpec.Misfire.Skip), kit.clock.instant().minusSeconds(60))
        assertEquals(true, factory.skipIfMisfire(skip, kit.store) != null)
        val fire = kit.claim(spec("other"), kit.clock.instant().minusSeconds(60))
        assertNull(factory.skipIfMisfire(fire, kit.store))
    }

    @Test
    fun `a claim within the threshold is not a misfire`() {
        val claim = kit.claim(spec().copy(misfire = JobSpec.Misfire.Skip), kit.clock.instant().minusSeconds(10))
        assertNull(factory.skipIfMisfire(claim, kit.store))
    }

    private fun specOf(schedule: Schedule, key: String = "job") = JobSpec(key, "h", schedule)
}
