# travako-core-store-memory

`InMemoryStore` (`io.arkitik.travako.store.memory`): a `TravakoStore` that keeps everything in memory behind one lock.
It is the reference store of the contract suite, and the quickest way to run the engine in a test, a demo or a
prototype. It keeps nothing after the process ends and cannot be shared between nodes, so do not use it in production.

```xml
<dependency>
    <groupId>io.arkitik.travako</groupId>
    <artifactId>travako-core-store-memory</artifactId>
    <version>${travako.version}</version>
</dependency>
```

```kotlin
val travako = TravakoEngine.builder().cluster("demo").store(InMemoryStore()).build()
```

`InMemoryStore(clock)` takes a `java.time.Clock` (the default is `Clock.systemUTC()`), so a test can move time. It
depends only on `travako-core-store`; the contract tests that check it are in
[travako-core-tck](../travako-core-tck/README.md), which uses this module at test scope.
