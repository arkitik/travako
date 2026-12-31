package io.arkitik.travako.store

import java.time.Instant

/** A RUNNING row as [RunnerStore.runningOf] sees it: enough to tell whether a run still holds its job. */
data class RunningRow(val key: String, val version: Long, val createdAt: Instant)
