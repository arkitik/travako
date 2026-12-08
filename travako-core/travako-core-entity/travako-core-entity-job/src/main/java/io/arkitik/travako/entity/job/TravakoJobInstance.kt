package io.arkitik.travako.entity.job

import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobInstanceTriggerType
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.entity.runner.TravakoSchedulerRunner
import jakarta.persistence.*
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 27 7:19 PM, **Mon, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
@Entity
@Table(
    uniqueConstraints = [
        UniqueConstraint(
            name = "travako_job_instance_key_server_unique",
            columnNames = [
                "jobKey", "serverKey"
            ]
        )
    ]
)
data class TravakoJobInstance(
    @Column(nullable = false, updatable = false)
    override val jobKey: String,
    @Column(nullable = false)
    override var jobClassName: String,
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var jobStatus: JobStatus,
    @Id
    override val uuid: String,
    @Column(nullable = false, updatable = false)
    override val serverKey: String,
    @Column(nullable = false)
    override var jobTrigger: String,
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var jobTriggerType: JobInstanceTriggerType,
    @ManyToOne(optional = true)
    @JoinColumn(
        foreignKey = ForeignKey(name = "travako_job_instance_runner_fk"),
        name = "runnerUuid"
    )
    override var assignedTo: TravakoSchedulerRunner? = null,
    @Column(nullable = false, updatable = false)
    override val creationDate: LocalDateTime = LocalDateTime.now(),
    @Column
    override var lastRunningTime: LocalDateTime? = null,
    @Column
    override var nextExecutionTime: LocalDateTime? = null,
    @Column(nullable = false)
    override var singleRun: Boolean,
) : JobInstanceDomain
