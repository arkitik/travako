package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertEquals

/** contracts/report-format.md. */
internal class MigrationReportTest {
    @Test
    fun `an empty report has zero counts`() {
        assertEquals(
            listOf("travako-migration-report 1", "found=0 migrated=0 skipped=0 state-changed=0 already-present=0"),
            MigrationReport().render(),
        )
    }

    @Test
    fun `counts add up and lines are sorted by cluster and key`() {
        val report = MigrationReport()
        report.migrated(2)
        report.skipped("b", "k2", SkipReason.KEY_TOO_LONG, "job_key")
        report.skipped("a", "k9", SkipReason.ALREADY_PRESENT, null)
        report.stateChanged("a", "r", StateChange("RUNNING", "WAITING"))
        report.warning("a", "c", ConversionNotes.CRON_NOTE)
        assertEquals("found=4 migrated=2 skipped=2 state-changed=1 already-present=1", report.summary())
        assertEquals(
            listOf(
                "SKIP cluster=a key=k9 reason=already%20present",
                "SKIP cluster=b key=k2 reason=key%20too%20long field=job_key",
                "STATE cluster=a key=r from=RUNNING to=WAITING",
                "WARN cluster=a key=c note=cron%20syntax%20not%20supported%20by%20the%20v4%20parser",
            ),
            report.details(),
        )
    }

    @Test
    fun `values with spaces, equals signs or percent signs are percent-encoded`() {
        val report = MigrationReport()
        report.skipped("my cluster", "a=b%", SkipReason.BAD_INTERVAL, null)
        assertEquals("SKIP cluster=my%20cluster key=a%3Db%25 reason=bad%20interval", report.details().single())
    }

    @Test
    fun `two reports of the same facts in another order are equal`() {
        fun build(order: List<String>) = MigrationReport().also { r ->
            order.forEach { r.skipped("c", it, SkipReason.UNKNOWN_STATUS, null) }
        }.render()
        assertEquals(build(listOf("a", "b", "c")), build(listOf("c", "a", "b")))
    }

    @Test
    fun `a report of a failed run starts its details with the partial line`() {
        val report = MigrationReport()
        report.migrated(2)
        report.skipped("a", "k", SkipReason.UNKNOWN_STATUS, null)
        report.interrupted("the v3 job migration failed and can be run again: deadlock")
        assertEquals(
            "PARTIAL reason=the%20v3%20job%20migration%20failed%20and%20can%20be%20run%20again%3A%20deadlock",
            report.details().first(),
        )
        assertEquals("SKIP cluster=a key=k reason=unknown%20status", report.details()[1])
    }
}
