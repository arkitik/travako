package io.arkitik.travako.store

import java.time.Instant

/** The single authoritative clock of a store (the database clock for a database store). */
interface StoreClock {
    fun now(): Instant
}
