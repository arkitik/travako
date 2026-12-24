package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SkipLockedSupportTest {
    @Test
    fun `skip-locked on a database that cannot skip locked rows fails at the start with a clear message`() {
        val failure = assertFailsWith<StoreFailure> {
            ExposedStore(TestDatabase().dataSource, ExposedStoreConfig(claimStrategy = ClaimStrategy.SKIP_LOCKED))
        }
        assertTrue("SKIP_LOCKED" in failure.message.orEmpty() && "PORTABLE" in failure.message.orEmpty())
    }
}
