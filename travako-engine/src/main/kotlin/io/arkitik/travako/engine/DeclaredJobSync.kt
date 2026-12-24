package io.arkitik.travako.engine

import io.arkitik.travako.JobSpec
import io.arkitik.travako.store.OnConflict

/** Writes the jobs declared on the builder to the store at `start()` according to the [SyncMode] (design 8). */
internal class DeclaredJobSync(
    private val writer: SpecWriter,
    private val specs: List<JobSpec>,
    private val mode: SyncMode,
) {
    fun sync() {
        when (mode) {
            SyncMode.DECLARED_WINS -> specs.forEach { writer.declare(it) }
            SyncMode.CREATE_ONLY -> specs.forEach { writer.upsert(it, OnConflict.KEEP) }
            SyncMode.OFF -> Unit
        }
    }
}
