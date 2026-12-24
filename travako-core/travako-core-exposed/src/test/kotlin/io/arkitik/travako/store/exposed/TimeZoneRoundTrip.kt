package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.TravakoStore
import java.time.Duration
import java.time.Instant
import java.util.TimeZone
import kotlin.test.assertEquals

/**
 * Stored times are instants: they come back unchanged whatever the default zone of the JVM is, also for the two
 * instants that share one local time when daylight saving ends (spec edge case: database zone differs).
 */
internal object TimeZoneRoundTrip {
    private val INSTANTS = listOf(
        Instant.parse("2026-11-01T05:30:00Z"),
        Instant.parse("2026-11-01T06:30:00Z"),
        Instant.parse("2026-03-08T07:30:00Z"),
    )

    fun check(store: TravakoStore, zone: String) {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            INSTANTS.forEachIndexed { index, at ->
                val spec = JobSpec("tz$index", "h", Schedule.every(Duration.ofHours(1)))
                store.upsertJob(NewJob("c", spec, at))
                assertEquals(at, store.find("c", "tz$index")?.nextFireAt, "$at in $zone")
            }
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
