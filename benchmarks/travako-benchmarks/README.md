# travako-benchmarks

Measures the design section 13 targets of Travako 4.0. It is **not** part of the root `<modules>` and is **never
published** (`maven.deploy.skip=true`); build it on its own, after the root reactor has been installed locally
(`mvn -DskipTests install` in the repository root).

```
cd benchmarks/travako-benchmarks
mvn -DskipTests package                     # creates target/travako-benchmarks.jar and target/lib/
java -jar target/travako-benchmarks.jar all --db h2
```

## Running

`java -jar target/travako-benchmarks.jar <scenario> [--db h2|postgres] [--url jdbc-url] [--user name]
[--nodes 3] [--seconds 60] [--runs 20]`

| Scenario   | What it does                                                                                              |
|------------|-----------------------------------------------------------------------------------------------------------|
| `idle`     | One node with a handler registered, no jobs: statements per minute (and UPDATE/INSERT among them), threads. |
| `fire`     | `--nodes` started nodes; `--runs` one-time jobs scheduled from a node that is not started; UPDATE/INSERT per fire, net of the idle rate. |
| `latency`  | The same cluster; time from `schedule` (on a node that cannot claim) to the handler running on any node, at random poll phases; plus a labelled same-node row. |
| `recovery` | A child JVM claims a job and is killed with `destroyForcibly`; time until another node runs it.            |
| `all`      | The four above, as one table.                                                                              |

A node that only schedules is built but never started. A started node wakes its own poller when it schedules, so it would
run the job itself and the latency and the claim traffic would not be the cluster's.

### On H2

`--db h2` (the default) needs nothing; any other name than `h2` or `postgres` is refused. `idle`, `fire` and `latency` use an in-memory database; `recovery` needs a second
process, so it uses a file database in `java.io.tmpdir` (`AUTO_SERVER`).

### On PostgreSQL

Create an empty database, then:

```
export TRAVAKO_BENCH_DB_PASSWORD='<set outside the repository>'
java -jar target/travako-benchmarks.jar all --db postgres \
  --url jdbc:postgresql://localhost:5432/travako --user travako
```

The password is read only from `TRAVAKO_BENCH_DB_PASSWORD`; there is no password argument, so it never lands in a
process list or shell history. The harness creates the Travako tables (`SchemaMode.CREATE`) and **deletes all rows** of
`travako_job` and `travako_runner`: use a scratch database.

## What each number is compared to

| Measure                                   | Design target (section 13)                          | Verdict rule                                    |
|-------------------------------------------|-----------------------------------------------------|-------------------------------------------------|
| Idle statements per node per minute       | about 24 (poll 12 + heartbeat 12); v3 about 35-40   | `within` up to 10% over 24; otherwise `MISSED`. |
| UPDATE/INSERT per job fire (cluster, net) | about 2: one claim UPDATE and one completion UPDATE | `within` up to 25% over 2; more means contention or extra writes. |
| Change latency across nodes (p50/p95/max)| up to `poll.max-interval` (5 s)                     | p95 against 5000 ms.                            |
| Crashed-node recovery                     | at most `lease + heartbeat` = 40 s                  | measured time against 40000 ms.                 |
| Threads added by one node                 | 2 coordination + `workers`                          | informational.                                  |

The rows marked `informational` (all statements per fire, `schedule()` statements, same-node latency) have no design
target. A `MISSED` is reported as it is: the harness does not change the engine or the targets.

Statements are counted by wrapping the data source (every `execute*` call on a statement of a pooled connection), so
what is counted is what the database receives from Travako, not Hikari housekeeping. UPDATE/INSERT/DELETE/MERGE are
counted by the start of the SQL text. Idle figures vary by a few statements between runs (the first poll after a
start, lease reclaims), so compare runs of at least 60 s.

Footprint rows (7 jars, main LOC against about 3,000, POMs, core dependencies) come from `scripts/footprint.sh`; it counts
all seven jars including the starter and shows the total with and without the test kit.

## Results

QC's measured numbers are in the release notes draft (`docs/release-notes-4.0.0.md`); a benchmark report document has not
been written. Run `all` and copy its table into one when it is. The author has not compiled or run this module in this
round (the numbers above come from QC's runs of the first version).
