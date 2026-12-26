package io.arkitik.travako.liquibase

import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val ZONE_PARAMS = mapOf("travako.zone" to "Asia/Amman")
private val NOON_UTC = Instant.parse("2026-12-25T09:00:00Z")

/** One v3 row of the representative set and what the v4 row must be (written from the spec, not from the code). */
private data class Case(val row: V3Row, val status: String, val type: String, val expr: String)

/** US1 and US5: the 20 representative jobs (SC-001) and the report. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class RepresentativeContract(target: MigrationTarget) : MigrationBase(target) {
    private fun representative(): List<Case> {
        val cases = mutableListOf<Case>()
        listOf("WAITING", "DOWN", "RUNNING", "DONE").forEach { status ->
            val v4 = if (status == "DONE") "DONE" else "WAITING"
            cases += Case(V3Row("cron-$status", status = status), v4, "CRON", "0 0 * * * *")
            val rate = V3Row("rate-$status", status = status, type = "DURATION", trigger = "30000ms")
            cases += Case(rate, v4, "FIXED_DELAY", "PT30S")
            val once = V3Row("once-$status", status = status, type = "DURATION", trigger = "1000ms", single = true)
            cases += Case(once, v4, "ONCE", NOON_UTC.toString())
        }
        listOf("cron", "rate", "once").forEach { kind ->
            val waiting = cases.first { it.row.key == "$kind-WAITING" }
            cases += waiting.copy(row = waiting.row.copy(key = "$kind-billing", cluster = "billing"))
        }
        return cases
    }

    private fun extras(): List<V3Row> = listOf(
        V3Row("params-a", params = mapOf("empty" to "", "none" to null, "text" to """a "b" \ é""")),
        V3Row("params-b", params = (1..30).associate { "k$it" to "v$it" }),
        V3Row("last-run", last = LocalDateTime.of(2026, 12, 24, 12, 0)),
        V3Row("later-syntax", trigger = "0 0 0 L * *"),
        V3Row("no-next", next = null),
    )

    private fun check(job: Map<String, String?>, case: Case, window: LongRange) {
        val name = case.row.key
        assertEquals("class:com.acme.Job", job["handler"], name)
        assertEquals(case.status, job["status"], name)
        assertEquals(case.type, job["schedule_type"], name)
        assertEquals(case.expr, job["schedule_expr"], name)
        assertEquals(if (case.type == "CRON") "Asia/Amman" else null, job["schedule_zone"], name)
        assertEquals("0", job["version"], name)
        val next = job["next_fire_at"]?.toLong()
        when {
            case.status == "DONE" -> assertNull(next, name)
            case.row.status == "RUNNING" -> assertTrue(next in window, name)
            else -> assertEquals(NOON_UTC.toEpochMilli(), next, name)
        }
    }

    @Test
    fun `twenty representative jobs are migrated with key, handler, schedule, params and state`() {
        val db = v3Database()
        val cases = representative()
        val rows = cases.map { it.row } + extras()
        assertEquals(20, rows.size, "the representative set has 20 jobs")
        V3Schema.insert(db.connection(), rows)
        val before = Instant.now().toEpochMilli()
        db.update(ZONE_PARAMS)
        val window = before..Instant.now().toEpochMilli()
        val c = db.connection()
        assertEquals(20L, Probe.count(c, "travako_job"))
        cases.forEach { check(Probe.job(c, it.row.cluster, it.row.key), it, window) }
        assertEquals("""{"empty":"","none":"","text":"a \"b\" \\ é"}""", Probe.job(c, "main", "params-a")["params"])
        assertEquals(30, Regex("""["]k\d+["]""").findAll(Probe.job(c, "main", "params-b")["params"].orEmpty()).count())
        val lastRun = Instant.parse("2026-12-24T09:00:00Z").toEpochMilli().toString()
        assertEquals(lastRun, Probe.job(c, "main", "last-run")["last_fire_at"])
        assertEquals("0 0 0 L * *", Probe.job(c, "main", "later-syntax")["schedule_expr"])
        assertEquals(20, Probe.jobs(c).map { it["id"] }.toSet().size)
    }

    @Test
    fun `skipped and state-changed jobs are reported in the file with counts that add up`() {
        val db = v3Database()
        val big = (1..300).associate { "key$it" to "x".repeat(250) }
        val rows = listOf(
            V3Row("ok"), V3Row("down", status = "DOWN"), V3Row("running", status = "RUNNING"),
            V3Row("odd", status = "PAUSED"), V3Row("k".repeat(200)), V3Row("big", params = big),
        )
        V3Schema.insert(db.connection(), rows)
        val file = Files.createTempFile("travako-report", ".txt")
        db.update(ZONE_PARAMS + ("travako.report-file" to file.toString()))
        val lines = Files.readAllLines(file)
        Files.delete(file)
        assertEquals("travako-migration-report 1", lines[0])
        assertEquals("found=6 migrated=3 skipped=3 state-changed=2 already-present=0", lines[1])
        assertTrue(lines.any { it.startsWith("SKIP cluster=main key=odd reason=unknown%20status field=job_status") })
        assertTrue(lines.any { it.contains("reason=key%20too%20long") })
        assertTrue(lines.any { it.contains("key=big reason=params%20too%20large field=params") })
        assertTrue("STATE cluster=main key=down from=DOWN to=WAITING" in lines)
        assertTrue("STATE cluster=main key=running from=RUNNING to=WAITING" in lines)
    }

    @Test
    fun `a job table that has its own server_key column is migrated as well`() {
        val db = v3Database(serverKey = true)
        V3Schema.insert(db.connection(), listOf(V3Row("a"), V3Row("b", cluster = "billing")))
        db.update(ZONE_PARAMS)
        val migrated = Probe.jobs(db.connection()).map { "${it["cluster_name"]}/${it["job_key"]}" }
        assertEquals(listOf("billing/b", "main/a"), migrated.sorted())
    }
}
