package io.arkitik.travako.sdk.domain.job.event

import io.arkitik.radix.develop.operation.Operator

/**
 * @author Ibrahim Al-Tamimi 
 * @since 16:57, Tuesday, 31/03/2026
 **/
interface JobEventDomainSdk {
    val cleanupDoneJobEvents: Operator<String, Unit>

    val cleanupJobEventStatesForDownRunners: Operator<String, Unit>
}