# Upgrading from Travako v3 to v4

v4 is a breaking release with an upgrade path for **data**, not for source code: your job classes are ported by hand
(this guide maps every v3 type), and your scheduled jobs are carried over by a Liquibase changelog.

## 1. Before you start

- **Stop all v3 nodes.** Rolling upgrades across the major version are not supported: v3 and v4 nodes use different
  tables and would not coordinate, so some jobs would run twice and some not at all.
- Back up the database. The migration only reads the v3 tables and adds the v4 tables; it never changes or removes a
  v3 table. Only the optional clean-up (step 6) removes them.
- Know the **zone** the v3 JVMs ran in (their default time zone, for example `Asia/Amman`). v3 stored local times
  without a zone; the migration needs it to convert them. It refuses to run without it (see "Troubleshooting").
- The migration reads the v3 tables **as released** (v2.4.5 and v3.0.3): the cluster is in `travako_server`, and each
  job points to it by `server_uuid`; the migration joins the two. It also reads a job table that has a `server_key`
  column, and it detects which of the two it finds. It does not alter any v3 table, so no preparation step is needed.

## 2. Steps

1. **Port the job classes** to the v4 API: implement `Job` (v3's `JobInstanceBean` and `StatefulTravakoJob` no longer
   exist) and **keep the class names**: migrated jobs get the handler `class:<FQCN>`, which the starter resolves to your
   `Job` bean of that class. Declare schedules as `JobSpec` beans, or leave them in the database.
2. Replace the v3 dependencies by `travako-starter-spring` (and `travako-liquibase` for the changelog); translate the
   settings with the table in section 4.
3. **Stop all v3 nodes.**
4. If you use a table prefix: **v3 puts an underscore between its prefix and the table name**, so the v3 setting
   `arkitik.travako.naming-strategy.prefix=app` gave the tables `app_travako_job_instance`, `app_travako_server`, and so
   on. Give the underscore yourself: use `app_` in `arkitik.travako.store.exposed.table-prefix` and in the changelog
   parameter `travako.table-prefix`. The v4 tables are then `app_travako_job` and `app_travako_runner`. The changelog
   stops, and changes nothing, when no v3 job table has the prefix you gave but one exists under another prefix (it names
   what it found, also with `travako.new-install=true`), and when a zone or a prefix is set and there is no v3 job table
   at all. So a wrong prefix cannot migrate nothing silently. The same schema cannot hold v3 tables of another
   prefix next to a new v4 install that uses a prefix; use another schema for it.
5. **Run the changelog** `db/changelog/travako/travako-changelog-master.xml` with `travako.zone` set (Liquibase Maven
   plugin, CLI or Spring Boot's Liquibase). It creates `travako_job` and `travako_runner`, then copies the jobs. Read the
   report (section 5). The parameters `travako.zone`, `travako.batch-size`, `travako.report-file` and `travako.drop-v3`
   are not part of what Liquibase checks later: the application may go on including this changelog without them, or
   with others. Keep `travako.table-prefix` the same, because it names the tables.
6. Start the v4 nodes. *Optionally*, after you have checked the jobs, run the changelog again with
   `travako.drop-v3=true` to remove the seven v3 tables (`travako_server` included). **That deletes the v3 data** and
   cannot be undone; it runs only when the migration has run, and never by default. Before it drops anything, in
   the run that drops, it checks that no table of yours has a foreign key to a v3 table; if one has, it stops, names it,
   and drops nothing. The tables are dropped referencing tables first (MySQL needs that) and without cascading, so a
   foreign key of yours is never removed: if the check missed one (on Oracle, a schema that cannot be seen), the database
   refuses that drop and the run fails there; the tables dropped before it stay dropped. On Oracle, a schema that was granted REFERENCES on a v3 table is reported and blocks the drop even if it has no foreign key; revoke the grant first.

Parameters of the changelog:

| Parameter | Default | Meaning |
|-----------|---------|---------|
| `travako.table-prefix` | empty | prefix of the v3 table names (read) and the v4 table names (written) |
| `travako.zone` | empty | zone id of the v3 JVM; required when the v3 job table has rows |
| `travako.new-install` | empty | `true` lets a run with a zone or a prefix go on when no v3 job table exists (a new install with a prefix) |
| `travako.batch-size` | 500 | jobs per batch and commit (1 to 1000) |
| `travako.report-file` | empty | also write the migration report to this file |
| `travako.drop-v3` | not defined | `true` removes the v3 tables after a successful migration |

Liquibase is not a dependency of `travako-liquibase`; it must be on the class path of the process that runs the changelog.

## 3. API mapping

| v3 | v4 |
|----|----|
| JobInstanceBean, TravakoJob (`@Bean`, `trigger`, `runJob()`) | `Job` bean (`run(ctx)`) plus a `JobSpec` bean for the schedule |
| StatefulTravakoJob (`executeJob(data): TravakoJobExecutionResult`) | `Job.run(ctx)`; throw for failure |
| TravakoJobExecutionData | `JobContext` |
| TravakoJobExecutionResult | no result type: return normally for success, throw for failure |
| JobInstancesRegistry (`registerJob { ... }`) | `Travako.schedule(jobSpec(...) { ... })`, or `scheduleIfAbsent` |
| `unregisterJob`, `updateJobParams`, `updateJobTrigger`, `jobRegistered` | `cancel`, `updateParams`, `reschedule`, `get(key) != null` |
| JobInstancesSource, TravakoJobInstanceProvider | `JobFactory` and handler registration |
| JobInstanceRestartProcessor | no equivalent: lease recovery is built in |
| TravakoJobBeanData, TravakoJobBeanDataBuilder | `JobSpec` and `JobSpec.builder(key, handler)` |
| Spring `CronTrigger` | `Schedule.Cron(expr, zone)` (the zone is now explicit) |
| Spring `PeriodicTrigger` (v3 never set fixed rate, so it ran with a **fixed delay**) | `Schedule.FixedDelay`; use `Schedule.FixedRate` only for a deliberate rate |
| `singleRun` / `oneTime()` | `Schedule.Once` (retry bounded by `maxAttempts`, then `FAILED`) |
| TravakoConfig, TravakoRunnerConfig, TravakoLeaderConfig, TravakoJobMisfiringConfig, TravakoNamingStrategyConfig, TravakoExposedDataSourceProperties | `TravakoProperties` (prefix `arkitik.travako`); see "Settings mapping" |

### Every v3 module and its public types

Each row is a v3 artifact, the public types it contained, and what replaces it. Everything marked "removed" was an
internal layer; nothing is needed in its place.

| v3 module | Public types | v4 |
|-----------|--------------|----|
| `travako-core` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-exposed` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-exposed-job` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-exposed-job-event` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-exposed-leader` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-exposed-runner` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-exposed-server` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-job` | `TravakoJobInstanceParamRepository`, `TravakoJobInstanceRepository` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-job-event` | `TravakoJobEventRepository`, `TravakoRunnerJobEventStateRepository` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-leader` | `TravakoLeaderRepository` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-runner` | `TravakoSchedulerRunnerRepository` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-adapter-server` | `TravakoServerRepository` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-domain` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-domain-job` | `JobInstanceDomain`, `JobInstanceParamDomain`, `JobInstanceTriggerType`, `JobStatus` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-domain-job-event` | `JobEventDomain`, `JobEventType`, `RunnerJobEventStateDomain` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-domain-leader` | `LeaderDomain` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-domain-runner` | `InstanceState`, `SchedulerRunnerDomain` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-domain-server` | `ServerDomain` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-exposed` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-exposed-job` | `TravakoJobInstance`, `TravakoJobInstanceParam`, `TravakoJobInstanceParamTable`, `TravakoJobInstanceTable` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-exposed-job-event` | `TravakoJobEvent`, `TravakoJobEventTable`, `TravakoRunnerJobEventState`, `TravakoRunnerJobEventStateTable` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-exposed-leader` | `TravakoLeader`, `TravakoLeaderTable` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-exposed-runner` | `TravakoSchedulerRunner`, `TravakoSchedulerRunnerTable` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-exposed-server` | `TravakoServer`, `TravakoServerTable` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-job` | `TravakoJobInstance`, `TravakoJobInstanceParam` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-job-event` | `TravakoJobEvent`, `TravakoRunnerJobEventState` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-leader` | `TravakoLeader` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-runner` | `TravakoSchedulerRunner` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-entity-server` | `TravakoServer` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-function` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-function-processor` | `PreProcessor`, `Processor` | removed; worker threads are inside `travako-engine` |
| `travako-core-function-transaction` | `TravakoTransactionalExecutor` | removed; transactions are inside `travako-core-store-exposed` |
| `travako-core-operation` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-operation-job` | `AssignJobsToRunnerOperationProvider`, `AssignedRunnerJobsOperationProvider`, `FetchJobInstanceOperationProvider`, `IsJobAssignedToRunnerRole`, `JobErrors`, `MarkJobAsDoneWaitingOperationProvider`, `MarkJobAsRunningOperationProvider`, `MarkJobAsWaitingOperationProvider`, `RegisterJobOperationProvider`, `RemoveRunnerJobsAssigneeOperationProvider`, `ServerJobsOperationProvider`, `UpdateJobOperationProvider` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-operation-job-event` | `EventIsProcessedForRunnerRole`, `InsertJobEventOperationProvider`, `JobEventErrors`, `OperationProviderMarkEventProcessedForRunner`, `PendingEventsForRunnerOperationProvider` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-operation-leader` | `CurrentLeaderOperationProvider`, `FetchServerLeaderOperationProvider`, `IsLeaderBeforeRole`, `LeaderErrors`, `RegisterLeaderServerOperationProvider`, `ServerAlreadyHaveRegisteredLeaderRole`, `ServerNotRegisteredLeaderRole`, `SwitchServerOperationProvider` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-operation-runner` | `ChangeRunnerStateToDownOperationProvider`, `ChangeRunnerStateToUpOperationProvider`, `CheckRegisteredAndUpRole`, `CheckRegisteredRole`, `CheckUnRegisteredRole`, `FetchOldestHeartbeatRunnerOperationProvider`, `FetchSchedulerRunnerOperationProvider`, `FetchServerSchedulerRunnerOperationProvider`, `FetchServerSchedulerRunningRunnersOperationProvider`, `LogRunnerHeartbeatOperationProvider`, `RegisterRunnerOperationProvider`, `RunnerDetailsOperationProvider`, `RunnerErrors`, `ServerRunnersOperationProvider` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-operation-server` | `FetchServerOperationProvider`, `IsServerRegisteredRole`, `RegisterServerOperationProvider`, `ServerAlreadyRegisteredRole`, `ServerErrors` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-job` | `JobInstancePortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-job-event` | `JobEventPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-jpa` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-jpa-job` | `JobInstanceJpaPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-jpa-job-event` | `JobEventJpaPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-jpa-leader` | `LeaderJpaPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-jpa-runner` | `RunnerJpaPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-jpa-server` | `ServerJpaPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-leader` | `LeaderPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-runner` | `RunnerPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-port-server` | `ServerPortContext` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-domain` | (aggregator POM, no types) | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-domain-job` | `JobCleanupDto`, `JobDomainDto`, `JobDomainSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-domain-leader` | `LeaderDomainSdk`, `LeaderDomainServerDto` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-domain-runner` | `RunnerDomainDto`, `SchedulerRunnerDomainSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-domain-server` | `ServerDomainDto`, `ServerDomainSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-job` | `AssignJobsToRunnerDto`, `AssignedJobsToRunnerDto`, `AssignedRunnerJobDto`, `CreateJobDto`, `JobDetails`, `JobInstanceSdk`, `JobKeyDto`, `JobRunnerKeyDto`, `JobServerDto`, `JobServerRunnerKeyDto`, `JobServerRunnerKeyNextExecutionDto`, `UpdateJobParamsDto`, `UpdateJobRequest`, `UpdateJobTriggerDto` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-job-event` | `EventDataDto`, `EventsDto`, `JobEventKeyDto`, `JobEventRunnerKeyAndUuidDto`, `JobEventRunnerKeyDto`, `JobEventSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-leader` | `IsLeaderBeforeDto`, `LeaderRunnerDetails`, `LeaderRunnerKeyDto`, `LeaderSdk`, `LeaderServerKeyDto` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-runner` | `RunnerDetails`, `RunnerKeyDto`, `RunnerServerKeyDto`, `SchedulerRunnerSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-sdk-server` | `ServerKeyDto`, `ServerSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-core-store` | (aggregator POM, no types) | `travako-core-store` (the store SPI, rewritten: five role interfaces and `TravakoStore`) |
| `travako-core-store-job` | `JobInstanceCreator`, `JobInstanceParamCreator`, `JobInstanceParamStore`, `JobInstanceParamStoreQuery`, `JobInstanceParamUpdater`, `JobInstanceStore`, `JobInstanceStoreQuery`, `JobInstanceUpdater` | `travako-core-store` (the store SPI, rewritten: five role interfaces and `TravakoStore`) |
| `travako-core-store-job-event` | `JobEventCreator`, `JobEventStore`, `JobEventStoreQuery`, `JobEventUpdater`, `RunnerJobEventStateCreator`, `RunnerJobEventStateStore`, `RunnerJobEventStateStoreQuery`, `RunnerJobEventStateUpdater` | `travako-core-store` (the store SPI, rewritten: five role interfaces and `TravakoStore`) |
| `travako-core-store-leader` | `LeaderCreator`, `LeaderStore`, `LeaderStoreQuery`, `LeaderUpdater` | `travako-core-store` (the store SPI, rewritten: five role interfaces and `TravakoStore`) |
| `travako-core-store-runner` | `SchedulerRunnerCreator`, `SchedulerRunnerStore`, `SchedulerRunnerStoreQuery`, `SchedulerRunnerUpdater` | `travako-core-store` (the store SPI, rewritten: five role interfaces and `TravakoStore`) |
| `travako-core-store-server` | `ServerCreator`, `ServerStore`, `ServerStoreQuery`, `ServerUpdater` | `travako-core-store` (the store SPI, rewritten: five role interfaces and `TravakoStore`) |
| `travako-deploy` | `SampleApp`, `SampleJobRegistry` | `samples/travako-sample-spring`, `samples/travako-sample-plain` |
| `travako-engine` | (aggregator POM, no types) | `travako-engine` (rewritten) |
| `travako-engine-job-misfiring` | `TravakoJobMisfiringConfig`, `TravakoJobMisfiringPortContext` | `travako-engine`: misfire handling is built in (`misfire` per job, `misfire-threshold`) |
| `travako-engine-job-recovery` | `TravakoJobRecoveryPortContext` | `travako-engine`: lease recovery is built in (`lease`, `heartbeat`) |
| `travako-core-sdk-domain-job-event` | `JobEventDomainSdk` | internal layers: replaced by `travako-core-store`, `travako-core-store-exposed` and `travako-engine` |
| `travako-engine-cleanup` | `TravakoCleanupConfig`, `TravakoCleanupPortContext` | `travako-engine`: old rows are purged by the housekeeper (section 4: `cleanup.*` settings) |
| `travako-protocol-job` | `StatefulTravakoJob`, `TravakoJob`, `TravakoJobExecutionData`, `TravakoJobExecutionResult` | `travako-protocol`: `Job`, `JobSpec`, `JobContext` (section "API mapping") |
| `travako-plugin` | (aggregator POM, no types) | removed |
| `travako-plugin-naming-strategy` | (aggregator POM, no types) | removed; the prefix is `store.exposed.table-prefix` |
| `travako-plugin-naming-strategy-default` | `TravakoDefaultNamingStrategyContext`, `TravakoNamingStrategyConfig` | removed; the prefix is `store.exposed.table-prefix` |
| `travako-protocol` | (aggregator POM, no types) | `travako-protocol` (rewritten: `Job`, `JobSpec`, `Schedule`, `Travako`, `JobView`, ...) |
| `travako-protocol-naming-strategy` | `TravakoExposedNamingStrategy` | removed; the prefix is `store.exposed.table-prefix` |
| `travako-starter` | (aggregator POM, no types) | `travako-starter-spring` |
| `travako-starter-job-bean` | `JobInstanceBean`, `JobInstanceRestartProcessor`, `StatefulTravakoJob`, `TravakoJob`, `TravakoJobExecutionData`, `TravakoJobExecutionResult` | `travako-protocol`: `Job`, `JobSpec`, `Schedule` (section "API mapping") |
| `travako-starter-job-registry` | `JobInstancesRegistry`, `TravakoJobBeanData`, `TravakoJobBeanDataBuilder` | `Travako` facade (`schedule`, `scheduleIfAbsent`, `cancel`, `updateParams`, `reschedule`, `get`) |
| `travako-starter-job-source` | `JobInstancesSource`, `TravakoJobInstanceProvider` | `JobFactory` and `class:` handlers, resolved by the starter |
| `travako-starter-processor` | `JobsSchedulerRegistry`, `RunnerJobExecutor`, `StartupErrors`, `TravakoLeaderConfig`, `TravakoProcessorStarter`, `TravakoRunnerConfig` | `travako-engine`, brought in by `travako-starter-spring` |
| `travako-starter-processor-core` | `TravakoConfig`, `TravakoCoreStartupErrors`, `TravakoProcessorCoreStarter` | `travako-engine`, brought in by `travako-starter-spring` |
| `travako-starter-spring-exposed-custom` | `CustomTravakoSpringExposedStarter`, `TravakoExposedDataSourceProperties` | `travako-starter-spring` (with or without `store.exposed.datasource.*`) |
| `travako-starter-spring-exposed-default` | `DefaultTravakoSpringExposedStarter` | `travako-starter-spring` (with or without `store.exposed.datasource.*`) |
| `travako-starter-spring-jpa-custom` | `CustomTravakoSpringJpaStarter` | no JPA store in 4.0; use `travako-starter-spring` (Exposed) on the same tables, or implement `TravakoStore` |
| `travako-starter-spring-jpa-default` | `DefaultTravakoSpringJpaStarter` | no JPA store in 4.0; use `travako-starter-spring` (Exposed) on the same tables, or implement `TravakoStore` |

## 4. Settings mapping

| v3 setting | v4 setting | Note |
|------------|------------|------|
| `arkitik.travako.config.server-key` | `arkitik.travako.cluster` | Same value; the v3 server key is the v4 cluster. |
| `arkitik.travako.config.runner.key` | `arkitik.travako.runner-id` | Optional; generated when absent. |
| `arkitik.travako.config.runner.heartbeat` | `arkitik.travako.heartbeat` | Default is now 10s; keep `lease` at least three heartbeats. |
| `arkitik.travako.config.runner.jobs-event` | (removed) | There are no job events. |
| `arkitik.travako.config.runner.duplication-detection` | (removed) | Duplicate runner ids are detected through the runner table. |
| `arkitik.travako.config.leader.switch` | (removed) | There is no leader. |
| `arkitik.travako.config.leader.jobs-assignee` | (removed) | Nodes claim due jobs themselves; see `poll.min-interval` and `poll.max-interval`. |
| `arkitik.travako.config.misfiring.enabled` | (removed) | Misfire handling is always on; choose `FireNow` or `Skip` per job. |
| `arkitik.travako.config.misfiring.run-interval-minutes` | (removed) | Misfires are found while polling. |
| `arkitik.travako.config.misfiring.threshold-seconds` | `arkitik.travako.misfire-threshold` | Now a duration (default 30s). |
| `arkitik.travako.config.cleanup.enabled` | (removed) | Housekeeping is always on; v3 module `travako-engine-cleanup` is gone. |
| `arkitik.travako.config.cleanup.run-interval-hours` | `arkitik.travako.housekeeping.interval` | A duration; the default is 1 hour (v3: 24). |
| `arkitik.travako.config.cleanup.jobs-age-in-days` | `arkitik.travako.housekeeping.retain-done` | A duration; how long finished jobs are kept. |
| `arkitik.travako.config.runner.thread-pool.pool-size` | `arkitik.travako.workers` | The number of worker threads (v3 default 10, v4 default 10). Set the same value, or the engine runs the default. |
| `arkitik.travako.config.runner.thread-pool.prefix` | (removed) | Worker threads are named `travako-worker-N` and cannot be renamed. |
| `arkitik.travako.naming-strategy.prefix` | `arkitik.travako.store.exposed.table-prefix` | v3 added an underscore: the v3 value `app` is `app_` here and in `travako.table-prefix`. |
| `arkitik.travako.database.exposed.datasource.*` | `arkitik.travako.store.exposed.datasource.*` | A dedicated pool owned by the store. |
| `arkitik.travako.database.datasource.*` | `arkitik.travako.store.exposed.datasource.*` | The JPA starters are gone; the same keys select a dedicated pool. |

## 5. What the migration does

Per v3 job (full tables in `specs/004-v3-data-migration/data-model.md`):

- Cluster is the v3 `server_key` (read from `travako_server` through `server_uuid`); the key is kept; the handler is
  `class:<job_class_name>`; two server keys give two clusters.
- Cron: the expression is copied and `schedule_zone` is `travako.zone`, except the weekday field (the sixth) when v4
  reads it differently from Spring. Then it is written as the list of days v3 ran on (Spring 6.2.8 and 7.0.6), Sunday
  as 7, and the report has a `WARN` note for the job: `SAT-SUN` becomes `6,7`, `7-TUE` becomes `1,2,7`, `*/2` (Monday,
  Wednesday, Friday, Sunday in Spring) becomes `1,3,5,7`, `SUN/2` becomes `7`. `7-7`, `7-SUN` and `SUN-SUN`, also with a
  step or in a list, ran on every day in v3 (Spring read the leading 7 as 0), so they become `1,2,3,4,5,6,7`; edit the
  job afterwards if Sunday only was meant. Plain fields (`MON-FRI`, `SUN`, `*`, lists of days) are copied. A repeat interval (`<millis>ms`) becomes
  `FIXED_DELAY` with the same period (ISO-8601), because v3 ran it with a fixed delay (the next run starts one period
  after the previous one ended). A one-time job becomes `ONCE` at its next execution time.
- State: waiting and down become waiting; **running becomes waiting and due now** (all v3 nodes are stopped); done stays
  done.
- `next_execution_time` was a local time of the v3 JVM; it is converted with `travako.zone`. A time in a daylight-saving
  gap moves forward by the gap, a time in an overlap takes the earlier offset. A missing time means "now".
- All params are copied into one JSON value, including empty values (a NULL value becomes an empty string).
- v3 had no retry, timeout or misfire settings per job; v4 jobs get `maxAttempts` 1, backoff 30 s, no timeout, `FireNow`.
- A job that cannot be carried over is **skipped and reported, never cut**: a key or handler over 190 characters, a
  cluster over 100, params over 65,535 bytes, an unknown status or trigger type, an interval that is not `<millis>ms`.
- The migration is repeatable: running it again, or after a failure part-way, adds only the missing jobs; a job that
  already exists in v4 is left as it is. Jobs are processed in batches, each committed on its own.

**The report** (in the Liquibase log, and in `travako.report-file` if set) has the counts (found, migrated, skipped,
state-changed) and one line per skipped job (cluster, key, reason), per state change and per warning. Cron syntax that
the v4 parser does not support (`L`, `W`, `#`, `@daily`) is copied and reported as a warning; fix those jobs before
starting v4, because the v4 engine refuses them.

## 6. Behaviour changes

- Cron expressions default to UTC rather than the JVM zone (the migration keeps your zone explicitly).
- Missed fires are coalesced (`FireNow`) instead of all being replayed.
- One-time jobs now stop after `maxAttempts` instead of retrying forever.
- Jobs can no longer overlap.
- Spring `Trigger` types other than cron and periodic are not supported (they never worked).
- Cron syntax: the built-in parser supports numbers, ranges, lists, steps, names and `?`; the Spring 6.1 extensions
  (`L`, `W`, `#`, macros such as `@daily`) are not supported in 4.0.

## 7. Measured time

The `slow` test (`mvn -pl travako-liquibase verify -Pslow`) migrates 100,000 jobs, with 500 jobs per batch. Measured on
an Apple Silicon Mac, with the databases in Testcontainers (H2 in the same process):

| Database | 100,000 jobs |
|----------|--------------|
| H2 | 35 s |
| PostgreSQL | 86 s |
| MySQL | 16 s |
| Oracle | 8 s |

These are one machine and one run each; expect other times on other hardware or a remote database.

## 8. Troubleshooting

- **"travako.zone is required"**: the v3 job table has jobs and no zone was given. Set `travako.zone` to the zone id of
  the v3 JVMs and run again; nothing was changed.
- **"has neither a server_uuid nor a server_key column"**: the table named `travako_job_instance` is not a Travako v3
  job table; check the prefix.
- **"no v3 job table named ... exists, but the schema has ..."**: the schema has v3 job tables, none with your prefix. Set
  `travako.table-prefix` to the text before `travako_job_instance` in the name it shows (for v3 `app` that is `app_`).
  Nothing was changed, nothing is recorded, so the corrected run works.
- **"no v3 job table was found (looked for ...)"**: a zone or a prefix is set, and the schema has no v3 job table. If this
  is a new install, set `travako.new-install=true`. Nothing was changed.
- **A job is skipped**: see its line in the report. Shorten the key, class name or params in v3 and **run the changelog
  again only if the migration did not finish**: once the migration change set has run, Liquibase records it and a re-run
  does nothing. To add a skipped job after a finished migration, create it with the v4 API (`Travako.schedule`) or fix
  the data and remove the row `v4.0.0-migrate-v3-jobs` from `DATABASECHANGELOG` so that the change set runs again (it adds
  only the jobs that are missing).
- **The migration stopped part-way**: run it again; the jobs that were committed stay, the rest are added. The report
  (log and `travako.report-file`) is written also when the run fails, starts with a `PARTIAL` line, and covers the batches
  that were committed.
- **`travako.drop-v3` stopped before dropping**: a table of yours has a foreign key to a v3 table; the message names it.
  Nothing was dropped.
