package io.arkitik.travako.engine

import io.arkitik.travako.JobSpec

/** Writes the jobs declared on the builder to the store at `start()` according to the [SyncMode] (design 8). */
internal class DeclaredJobSync(
    private val admin: JobAdmin,
    private val specs: List<JobSpec>,
    private val mode: SyncMode,
) {
    fun sync() {
        when (mode) {
            SyncMode.DECLARED_WINS -> specs.forEach { admin.schedule(it) }
            SyncMode.CREATE_ONLY -> specs.forEach { admin.scheduleIfAbsent(it) }
            SyncMode.OFF -> Unit
        }
    }
}
