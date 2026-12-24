package io.arkitik.travako.store

import java.time.Instant

/** The single authoritative clock of a store (the database clock for a database store). */
public interface StoreClock {
    public fun now(): Instant
}
