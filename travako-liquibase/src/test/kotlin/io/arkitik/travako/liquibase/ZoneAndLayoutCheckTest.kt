package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The zone rule when the v3 job table exists. */
internal class ZoneAndLayoutCheckTest : CheckBase() {
    @Test
    fun `a v3 table without jobs passes without a zone`() {
        V3Schema.create(db.connection(), "h2")
        check("")
    }

    @Test
    fun `a v3 table with jobs needs a zone that is a zone id`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        assertEquals(ZONE_REQUIRED, refusal(null))
        assertEquals(ZONE_REQUIRED, refusal("  "))
        assertTrue("travako.zone" in refusal("Mars/Base"))
        check("Asia/Amman")
    }
}
