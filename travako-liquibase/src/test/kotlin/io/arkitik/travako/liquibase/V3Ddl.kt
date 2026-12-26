package io.arkitik.travako.liquibase

/**
 * The DDL of the v3 tables as Exposed creates them from the table classes of the tag v3.0.3 (the same names, columns
 * and foreign keys; `TravakoJobInstanceTable` and the six others under `travako-core-entity-exposed`), in the types
 * each database gives them: `bool` is BOOLEAN, but CHAR(1) on Oracle; `datetime` is TIMESTAMP, DATETIME(6) on MySQL.
 * [prefix] is written in front of every table and constraint name, as v3 does (with its own underscore in it).
 */
internal class V3Ddl(dialect: String, private val prefix: String) {
    private val time = if (dialect == "mysql") "DATETIME(6)" else "TIMESTAMP"
    private val flag = if (dialect == "oracle") "CHAR(1)" else "BOOLEAN"
    private val id = "uuid VARCHAR(255) NOT NULL PRIMARY KEY, creation_date $time NOT NULL"

    private fun table(name: String, body: String) = "CREATE TABLE $prefix$name ($id, $body)"

    private fun fk(name: String, column: String, target: String) =
        "CONSTRAINT $prefix$name FOREIGN KEY ($column) REFERENCES $prefix$target (uuid)"

    private fun server() =
        table("travako_server", "server_key VARCHAR(255) NOT NULL, CONSTRAINT ${prefix}ts_key UNIQUE (server_key)")

    private fun runner() = table(
        "travako_scheduler_runner",
        "runner_key VARCHAR(255) NOT NULL, instance_state VARCHAR(50) NOT NULL, runner_host VARCHAR(255) NOT NULL, " +
            "server_uuid VARCHAR(255) NOT NULL, last_heartbeat_time $time, " +
            "${fk("tsr_server_fk", "server_uuid", "travako_server")}, " +
            "CONSTRAINT ${prefix}tsr_key UNIQUE (runner_key, server_uuid, runner_host)",
    )

    private fun job() = table(
        "travako_job_instance",
        "job_key VARCHAR(255) NOT NULL, job_class_name VARCHAR(255) NOT NULL, job_status VARCHAR(50) NOT NULL, " +
            "server_uuid VARCHAR(255) NOT NULL, job_trigger VARCHAR(255) NOT NULL, " +
            "job_trigger_type VARCHAR(255) NOT NULL, runner_uuid VARCHAR(255), last_running_time $time, " +
            "next_execution_time $time, single_run $flag NOT NULL, " +
            "${fk("tji_server_fk", "server_uuid", "travako_server")}, " +
            "${fk("tji_runner_fk", "runner_uuid", "travako_scheduler_runner")}, " +
            "CONSTRAINT ${prefix}tji_key_server UNIQUE (job_key, server_uuid)",
    )

    private fun param() = table(
        "travako_job_instance_param",
        "job_uuid VARCHAR(255) NOT NULL, field_key VARCHAR(255) NOT NULL, field_value VARCHAR(255), " +
            "${fk("tjip_job_fk", "job_uuid", "travako_job_instance")}, " +
            "CONSTRAINT ${prefix}tjip_key UNIQUE (job_uuid, field_key)",
    )

    private fun leader() = table(
        "travako_leader",
        "runner_uuid VARCHAR(255) NOT NULL, server_uuid VARCHAR(255) NOT NULL, last_modified_date $time NOT NULL, " +
            "${fk("tl_runner_fk", "runner_uuid", "travako_scheduler_runner")}, " +
            "${fk("tl_server_fk", "server_uuid", "travako_server")}, " +
            "CONSTRAINT ${prefix}tl_server UNIQUE (server_uuid)",
    )

    private fun event() = table(
        "travako_job_event",
        "job_uuid VARCHAR(255) NOT NULL, event_type VARCHAR(50) NOT NULL, processed_flag $flag NOT NULL, " +
            fk("tje_job_fk", "job_uuid", "travako_job_instance"),
    )

    private fun state() = table(
        "travako_runner_job_event_state",
        "runner_uuid VARCHAR(255) NOT NULL, job_event_uuid VARCHAR(255) NOT NULL, " +
            "${fk("trjes_runner_fk", "runner_uuid", "travako_scheduler_runner")}, " +
            "${fk("trjes_event_fk", "job_event_uuid", "travako_job_event")}, " +
            "CONSTRAINT ${prefix}trjes_unique UNIQUE (runner_uuid, job_event_uuid)",
    )

    /** The seven v3 tables, each after the tables it points to. */
    fun released(): List<String> = listOf(server(), runner(), job(), param(), leader(), event(), state())

    /** The shape with `server_key` on the job table (no released version has it), with the params table only. */
    fun serverKey(): List<String> = listOf(
        table(
            "travako_job_instance",
            "job_key VARCHAR(255) NOT NULL, job_class_name VARCHAR(255) NOT NULL, job_status VARCHAR(50) NOT NULL, " +
                "server_key VARCHAR(255) NOT NULL, job_trigger VARCHAR(255) NOT NULL, " +
                "job_trigger_type VARCHAR(255) NOT NULL, runner_uuid VARCHAR(255), last_running_time $time, " +
                "next_execution_time $time, single_run $flag NOT NULL, " +
                "CONSTRAINT ${prefix}tji_key_server UNIQUE (job_key, server_key)",
        ),
        param(),
    )
}
