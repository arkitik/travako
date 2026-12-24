# travako-engine

The framework-free Travako scheduling engine: a cluster of nodes shares one store, and every job runs once per due
moment on one node. No Spring, no leader. Depends only on `travako-protocol`, `travako-core-store`, kotlin-stdlib and
slf4j-api.

## Minimal example

```kotlin
val travako = TravakoEngine.builder()
    .cluster("billing")
    .store(myStore)                                    // a TravakoStore, e.g. InMemoryStore() in tests
    .handler("report") { ctx -> println("run ${ctx.jobKey}") }
    .build()
travako.start()
travako.schedule(jobSpec("nightly", "report") { schedule(Schedule.cron("0 0 2 * * *")) })
// ... later: travako.close() hands running jobs back and deregisters this node
```

It works from Java too (`JavaSmokeTest`): `TravakoEngine.builder()`, `JobSpec.builder(key, handler)`, the
`Schedule.cron`, `every`, `afterEach` and `once` factories, `new InMemoryStore()`, and try-with-resources on `Travako`
(`close()` throws no checked exception).

## More

- Builder settings and defaults: `specs/001-scheduler-engine/contracts/engine-builder.md`.
- Store contract and how to test your own store: [travako-core-tck](../travako-core/travako-core-tck/README.md).
- Design: [docs/design/v4-design.md](../docs/design/v4-design.md).
