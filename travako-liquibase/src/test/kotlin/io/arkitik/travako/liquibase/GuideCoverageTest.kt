package io.arkitik.travako.liquibase

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SC-005 and FR-010, FR-011: every public v3 type, setting and module is in the upgrade guide, and the guide says that
 * all v3 nodes are stopped first and that rolling upgrades are not supported. The list `v3/public-surface.txt` was
 * made from the v3 sources (commit e201c8f), plus what v3.0.3 added.
 */
internal class GuideCoverageTest {
    private val guide = File(System.getProperty("basedir") ?: ".").resolve("../docs/upgrade-v3-to-v4.md").readText()

    private fun surface(): List<Pair<String, String>> =
        javaClass.getResourceAsStream("/v3/public-surface.txt")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() }.map { it.substringBefore(':') to it.substringAfter(':') }

    @Test
    fun `every public v3 module, type and setting appears in the guide`() {
        val surface = surface()
        assertEquals(setOf("module", "type", "setting"), surface.map { it.first }.toSet())
        val missing = surface.filterNot { (_, name) -> "`$name`" in guide }
        assertTrue(missing.isEmpty(), "missing from docs/upgrade-v3-to-v4.md: $missing")
    }

    @Test
    fun `the guide says stop all v3 nodes, no rolling upgrade, and names the zone, the prefix and opt-ins`() {
        listOf(
            "Stop all v3 nodes", "Rolling upgrades across the major version are not supported", "travako.zone",
            "travako.drop-v3", "travako.new-install", "app_", "travako-engine-cleanup",
            "arkitik.travako.config.cleanup.run-interval-hours",
        ).forEach { assertTrue(it in guide, "the guide lacks: $it") }
    }
}
