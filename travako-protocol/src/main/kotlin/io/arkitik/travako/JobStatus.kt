package io.arkitik.travako

/** Lifecycle state of a job (data-model.md, state transitions). */
public enum class JobStatus { WAITING, RUNNING, PAUSED, DONE, FAILED }
