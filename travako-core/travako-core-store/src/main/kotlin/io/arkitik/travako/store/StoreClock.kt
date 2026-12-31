package io.arkitik.travako.store

import java.time.Instant

/**
 * The single authoritative clock of a store (the database clock for a database store). [now] may throw when the store
 * cannot be reached; a run that has already started is then judged by the time read at its start (design 8).
 */
interface StoreClock {
    fun now(): Instant
}
