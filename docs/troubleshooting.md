# Troubleshooting

Start with the application log: search for the job key. Then read the two tables.

## Where one job goes in the code

| Step | File |
|---|---|
| Claim a due job | `travako-engine/.../loop/PollLoop.kt`, then the store's `claimDue` |
| Resolve the handler and check misfire | `travako-engine/.../run/JobRunner.kt` |
| Call your `Job` | `travako-engine/.../run/RunExecutor.kt` |
| Store the outcome | `travako-engine/.../run/Completions.kt`, then the store's `complete` |
| Keep leases alive | `travako-engine/.../loop/HeartbeatLoop.kt` |
| Retry kept outcomes, find lost leases, reclaim expired ones | `travako-engine/.../loop/LeaseSweep.kt` |
| Cancel runs when heartbeats stop succeeding | `travako-engine/.../loop/LeaseWatch.kt` |
| Purge old rows and report overdue jobs | `travako-engine/.../loop/HousekeepingLoop.kt` |

## What the log says

All loggers are under `io.arkitik.travako`. Set it to `DEBUG` to see every claim and success.

| Level | Message starts with | Meaning |
|---|---|---|
| INFO | `Travako runner X started` | The store, handlers, declared jobs and timings of this node |
| WARN | `Job X failed` | The job threw or timed out; the stack trace follows |
| WARN | `Travako operation 'X' failed` | A store call (or the work around a run) failed; the stack trace follows |
| WARN | `No handler X on this node` | The claim was handed back; this node cannot run that handler |
| WARN | `Job X (handler Y) was due at` | Overdue and unclaimed: no node has the handler, or all workers are busy |
| WARN | `Lease of job X was lost` | Another node may now run the job; this run was asked to cancel |
| WARN | `No successful heartbeat within the lease` | The database is unreachable or hung; the run was asked to cancel |
| WARN | `Job X was removed or its lease lost` | The result of this run was not recorded |
| INFO | `Job X was cut short` | Shutdown or a lost lease stopped the run; it will run again |
| WARN | `The store refused the outcome of job X` | The run ended but its result cannot be saved yet |
| WARN | `N jobs still running after` | Shutdown timeout passed; the runs were cancelled |
| WARN | `N loops still wait for the store`, `No answer from the store in` | The database did not answer during shutdown; the node stopped without it |
| WARN | `The database clock went back by` | The database clock was set back (or its last answer was slow); waiting jobs run that much later |
| ERROR | `Skipping the damaged job row` | The row cannot be read and is left alone for a while |
| INFO | `Job X skipped the fire at` | Misfire policy `Skip` |
| INFO | `Reclaimed N jobs` | Expired leases were taken back |
| INFO | `Travako runner X stopping` / `stopped` | Shutdown |

During a database outage each node repeats `Travako operation ... failed` every few seconds.

While a job runs, its thread is named `travako-worker-N [job-key]` and the log context (MDC) holds `travako.job`,
`travako.runner` and `travako.fence`. Add them to your log pattern, for example `%X{travako.job}` in Logback.

## From code

`travako.get(key)` returns the status, next fire time, owner, attempt, `lastError` and `leaseUntil`.
`lastError` is the exception class and message; keep secrets out of exception messages.

## The tables

Times are epoch milliseconds. Add your table prefix if you set one.

```sql
SELECT job_key, handler, status, next_fire_at, owner, lease_until, attempt, version, last_error
  FROM travako_job WHERE cluster_name = ? AND job_key = ?;
SELECT runner_id, host, runner_state, started_at, last_heartbeat
  FROM travako_runner WHERE cluster_name = ?;
```

## A job does not run

1. Find the start line of a node: is it in the right cluster, and is the handler listed?
2. No row: the job was never declared (check `sync`), was cancelled or purged, or you are looking at another cluster
   or table prefix. A finished one-time job is remembered only while a
   node declares it, or for `retain-done`. If it ran again, check that every node declares it (`scheduleIfAbsent` at
   startup is not a declaration).
3. `PAUSED`: resume it. `DONE` or `FAILED`: read `last_error`.
4. `WAITING` with `next_fire_at` in the future: not due yet; after a failure this is the retry delay.
5. `WAITING` and overdue: look for store failures, `No handler`, or a damaged row. All workers may be busy.
6. No runner row with state `UP` and a recent `last_heartbeat`: no node is alive.

## The database hangs

Travako sets no query timeout of its own. Without a socket timeout a call to a database that stops answering (a lost
network, a hung server) blocks its thread until the operating system gives up. Running jobs are still cancelled in time
and `close()` still returns, but the node cannot work until then. Give the `DataSource` a socket timeout below `lease`:

| Driver | Property | Unit | For 20 s |
|---|---|---|---|
| PostgreSQL | `socketTimeout` | seconds | `20` |
| MySQL, MariaDB | `socketTimeout` | milliseconds | `20000` |
| Oracle | `oracle.jdbc.ReadTimeout` | milliseconds | `20000` |

It also ends slow queries of the application on the same `DataSource`. If those need longer, give Travako its own pool
(`store.exposed.datasource.*`).

## A job ran twice

1. Look for `Lease of job X was lost`, `No successful heartbeat within the lease` or `result not recorded`, and for
   heartbeat failures just before. A node that cannot reach the database loses its jobs to other nodes. It cancels its
   runs shortly before the lease ends, but a job that does not check `isCancelled` keeps running.
2. Compare `travako.runner` and `travako.fence` in the log lines of both runs.
3. `Job X was cut short`: the first run was stopped by shutdown or a lost lease and handed back.
4. Two processes on one host with the same `runner-id`: the second releases the jobs of the first.
   Both then log `Lease of job X was lost` again and again. Give each process its own id, or leave it unset.
5. The same key in two clusters is two jobs.

Delivery is at least once. A job whose effect must happen once should use `ctx.idempotencyKey`.

## A job is stuck

1. `RUNNING` and `lease_until` keeps moving forward: the handler is still running or blocked. Take a thread dump and
   find the thread with the job key in its name. Set `timeout` on the job; it only helps if the code reacts to
   interrupts.
2. `RUNNING` and `lease_until` in the past: no live node of the cluster is reclaiming it.
3. `The store refused the outcome`: fix the database error printed with it.
4. To free a hung job, restart its node: shutdown hands its jobs back.
5. `RUNNING`, `lease_until` keeps moving, but its node is not running it: the node has a fixed `runner-id`, crashed, and
   its `travako_runner` row was deleted by hand before the restart. Never delete that row: the restart uses it to hand
   the old jobs back. To repair it, stop the node normally and start it again.

## A job keeps taking nodes down

A job that kills its whole process (out of memory, a native crash, `exitProcess`) runs again on the next node, without
end: crashes do not count as attempts.

1. Find it: nodes die shortly after the same job starts. Its row is `RUNNING` with `lease_until` in the past, and
   `version` grows by 2 with every crash while `attempt` stays. Other jobs that ran on the node look the same once.
2. Pause it with `travako.pause(key)` on any live node. A pause during a run holds even if that run crashes the node.
3. If no node stays up long enough, pause it in the database (add your table prefix):

   ```sql
   UPDATE travako_job SET status = 'PAUSED', version = version + 1
     WHERE cluster_name = ? AND job_key = ? AND status = 'WAITING';
   UPDATE travako_job SET pause_requested = 1
     WHERE cluster_name = ? AND job_key = ? AND status = 'RUNNING';
   ```

4. Fix the job, then `travako.resume(key)`.
