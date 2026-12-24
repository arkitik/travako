package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.engine.handler.JobFactory
import io.arkitik.travako.store.TravakoStore
import java.time.Clock

/** What the builder collected; validated before it gets here. */
internal data class EngineSettings(
    val cluster: String,
    val runnerId: String,
    val store: TravakoStore,
    val handlers: Map<String, Job>,
    val jobs: List<JobSpec>,
    val factory: JobFactory?,
    val listeners: List<TravakoListener>,
    val workers: Int,
    val config: EngineConfig,
    val clock: Clock,
)
