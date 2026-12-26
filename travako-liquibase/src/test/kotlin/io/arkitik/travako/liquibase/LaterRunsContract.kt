package io.arkitik.travako.liquibase

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

private val ZONE_PARAMS = mapOf("travako.zone" to "Asia/Amman")

/**
 * A migration is a one-off with parameters; the application's Liquibase goes on including the changelog without
 * them. Every later run, with other parameters or none, has to pass the validation of the recorded checksums.
 */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class LaterRunsContract(target: MigrationTarget) : MigrationBase(target) {
    @Test
    fun `after a migration a run with no parameters, another zone, batch size or report file passes validation`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(ZONE_PARAMS + ("travako.batch-size" to "2"))
        db.update()
        db.update(mapOf("travako.zone" to "Europe/Paris"))
        db.update(mapOf("travako.batch-size" to "100"))
        val file = Files.createTempFile("travako-later", ".txt")
        db.update(mapOf("travako.report-file" to file.toString()))
        Files.deleteIfExists(file)
        assertEquals(1L, Probe.count(db.connection(), "travako_job"))
    }

    @Test
    fun `after a migration a run with the drop flag, set or not, passes validation, and so does every run after it`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(ZONE_PARAMS)
        db.update(mapOf("travako.drop-v3" to "false"))
        db.update()
        db.update(mapOf("travako.drop-v3" to "true"))
        db.update(mapOf("travako.drop-v3" to "true", "travako.zone" to "Europe/Paris"))
        db.update()
        assertEquals(1L, Probe.count(db.connection(), "travako_job"))
    }

    @Test
    fun `a new install without a zone and later runs with a zone or other parameters pass validation`() {
        val db = database()
        db.update()
        db.update(ZONE_PARAMS)
        db.update(mapOf("travako.batch-size" to "10", "travako.zone" to "Europe/Paris"))
        assertEquals(0L, Probe.count(db.connection(), "travako_job"))
    }
}
