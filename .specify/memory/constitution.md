# Travako Constitution

Travako v4 is a clustered job scheduler library: several application instances share one store, and every job
runs on one instance at a time. The technical design is `docs/design/v4-design.md`; this constitution holds the
rules that every spec, plan and change must obey.

## Core Principles

### I. Single Responsibility, Small Units (NON-NEGOTIABLE)

Every class MUST have one responsibility, describable in one sentence without "and". The build MUST enforce
these limits on production code: a class has at most 150 lines, a function at most 20 lines, at most 4
parameters, cyclomatic complexity at most 8, nesting depth at most 3, at most 10 functions per class and at most
3 returns per function. Tests are exempt from the size limits. Plain data carriers (data classes and sealed
hierarchies that hold values and no behaviour) are exempt from the parameter limit. A suppression MUST carry an
inline comment that says why.

Rationale: v3 reached 65 POMs and 9,300 lines for what is one conditional UPDATE per state change. Small
single-purpose classes are the cheapest way to keep v4 light.

### II. Simple Structure: Two Layers, Few Interfaces

The code has two layers only: the engine, and the store roles it calls. There MUST be no service layer, no DTOs
that mirror records, and no mappers between identical shapes. An interface MUST exist only at a real boundary
(the public API, the store roles, `JobFactory`, `Loop`, `Clock`); there MUST be no interface per class. Class
names MUST say what the class does: names ending in `Impl`, `Manager`, `Util`, `Utils`, `Helper` or `Processor`,
and packages named `util`, `common`, `helper` or `support`, are forbidden. Declarations are `internal` by
default; only the protocol, the store SPI, the engine entry point and the starter's properties are public.

Rationale: layers and names are where v3 lost its clarity; a reader should find any behaviour in one hop.

### III. Framework-Free Core

`travako-protocol`, `travako-core-store` and `travako-engine` MUST NOT depend on Spring, Exposed or JDBC.
Framework code MUST live only in `travako-starter-spring`, and persistence code only in the store modules.
Annotations and annotation processing MUST NOT be used to declare jobs or wire the engine: jobs are plain
`Job` and `JobSpec` values and beans. Dependencies point one way: protocol, then core-store, then engine;
`travako-core-store-exposed`, `travako-core-store-memory` and `travako-core-tck` depend only on `travako-core-store` (the TCK also on the memory store at test scope).

Rationale: a framework-free engine is usable without Spring, testable without a database, and keeps the store
replaceable.

### IV. Correct Under Failure by Construction

Coordination MUST rely on the job row, not on a leader or on events: a job is claimed with one conditional
update, carries a lease and a version, and every completion is fenced by that version. Delivery is at-least-once;
no code may claim exactly-once. Time comparisons MUST use the store's clock, never a node's local clock. No
operation may hold a lock or a transaction across running job code. Every state change MUST be atomic on its
own, so that any node can crash at any point and another node recovers its work from the row alone.

Rationale: these rules replace v3's leader, assignment and event tables, which were its main source of races.

### V. Test-First, Contract-Verified

Every production class that has behaviour MUST have one test class of the same name in the same package, written
before or with the class; plain data carriers and interfaces are covered by the tests of the classes that use
them. The store roles MUST be verified by the shared contract suite in `travako-core-tck`; any store,
including the default Exposed store and `InMemoryStore`, passes it before use. Engine behaviour MUST be tested
without a database, using `InMemoryStore` and a controllable clock. Concurrency claims (no double claim, no
overlap, recovery after a crash) MUST be covered by a multi-threaded or multi-engine test. Behaviour without a
test MUST NOT be merged.

Rationale: v3 had no tests at all; v4's guarantees are only as good as the tests that prove them.

## Technology and Structure Constraints

- Language and build: Kotlin on the JVM 21, built with Maven. Sources live in `src/main/kotlin` and
  `src/test/kotlin`.
- Modules (eight jars and two aggregator POMs): `travako-protocol`; `travako-core` containing
  `travako-core-store`, `travako-core-store-memory` (owner decision 2026-12-26), `travako-core-store-exposed` and `travako-core-tck`; `travako-engine`; `travako-starter`
  containing `travako-starter-spring`; and `travako-liquibase`. A new module needs an amendment of this
  constitution.
- Packages: one root package per module (`io.arkitik.travako` for the protocol, then `.store`, `.store.memory`, `.store.exposed`,
  `.store.tck`, `.engine`, `.starter.spring`), at most one level of sub-packages named by feature, and no
  package split across modules.
- The engine's runtime dependencies are limited to the Kotlin standard library and the SLF4J API. The radix
  framework MUST NOT be used.
- Persistence: all store operations are portable conditional writes. Database-specific optimisations MAY be added
  only as opt-in strategies behind the same store contract.
- Errors use the small typed hierarchy in the protocol. `catch (Throwable)` is allowed only where job code runs
  and where listeners are called.

## Development Workflow and Quality Gates

- Work follows Spec Kit: spec (what and why), plan (how, with a constitution check), tasks, then implementation.
  A plan MUST state how it complies with each principle, and explain any justified deviation.
- `mvn verify` MUST run, and fail on, detekt (size, complexity, naming and import rules), Maven Enforcer
  (module dependency direction) and ArchUnit package rules, in addition to all tests.
- Commits follow Conventional Commits; a breaking change uses `!` or a `BREAKING CHANGE:` footer.
- Every change that alters a store contract rule or a public API updates `docs/design/v4-design.md` in the
  same change.

## Governance

This constitution supersedes other practices for the Travako code base. An amendment requires a written
proposal that states the principle affected and the reason, review by the maintainers, and, where existing code
would break a new rule, a migration plan. The version follows semantic versioning: a MAJOR change removes or
redefines a principle, a MINOR change adds a principle or section or materially expands guidance, a PATCH change
only clarifies wording. Every review MUST check compliance with these principles; complexity that a principle
forbids MUST be justified in the plan or removed.

**Version**: 1.0.1 | **Ratified**: 2026-12-24 | **Last Amended**: 2026-12-24
