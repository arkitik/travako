# travako-deploy

Not part of the root build (it is not in the root `<modules>`), so it is never built by CI or published.

A runnable sample, not a published artifact. It starts two engine nodes of one cluster in one JVM, sharing one
`InMemoryStore`, and shows what the engine does:

| Job | What it shows |
| --- | --- |
| `every-2s`, `cron-5s` | every due moment runs on exactly one of the two nodes |
| `flaky-report` | fails twice, succeeds on try 3 (`maxAttempts=3`, 1 s backoff); the `idempotencyKey` is the same on all tries |
| `slow-sync` | needs 5 s, allowed 1 s: interrupted, `isCancelled` set, counted as a failure |
| `one-shot` | `Schedule.once`, ends `DONE`, carries a param |

Halfway through, `node-a` is closed gracefully and `node-b` carries on alone. At the end the job states and the
finished-run count per node and job are logged.

## Run

```
mvn -q install -DskipTests                           # root build: installs the engine modules
mvn -q -f travako-deploy/pom.xml exec:java -Dexec.args=40     # seconds to run, default 40
```

## Use it as a template

`SampleApp.kt` is the whole wiring: `TravakoEngine.builder().cluster(..).runnerId(..).store(..).handler(..).job(..)
.listener(..).build()`, then `start()` and `close()`. To use your own store, replace `InMemoryStore()` with any
`TravakoStore` (see `travako-core/travako-core-tck/README.md`; `InMemoryStore` is in `travako-core/travako-core-store-memory`); the database store arrives with spec 002 and the Spring
Boot starter with spec 003.
