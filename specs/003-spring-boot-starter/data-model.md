# Data Model: Spring Boot Starter

The starter stores nothing. Its model is the bound settings and the rules between them.

## Settings (`arkitik.travako.*`, class `TravakoProperties`)

Defaults and meaning are design 10, repeated here as the source for tests (`TravakoPropertiesTest`,
`ConfigurationMetadataTest`). Constraints are enforced by `PropertyRules`; messages name the full key.

| Key                                   | Type                       | Default                         | Rule                                                           |
|---------------------------------------|----------------------------|---------------------------------|----------------------------------------------------------------|
| `cluster`                             | String                     | none (required)                 | present and not blank                                          |
| `runner-id`                           | String?                    | `<hostname>-<random>` (engine)  | not blank when set                                             |
| `workers`                             | Int                        | `10`                            | at least 1                                                     |
| `poll.min-interval`                   | Duration                   | `100ms`                         | positive                                                       |
| `poll.max-interval`                   | Duration                   | `5s`                            | at least `poll.min-interval`                                   |
| `poll.batch-size`                     | Int?                       | `workers` (engine)              | at least 1 when set                                            |
| `heartbeat`                           | Duration                   | `10s`                           | positive                                                       |
| `lease`                               | Duration                   | `30s`                           | at least 3 times `heartbeat`                                   |
| `shutdown-timeout`                    | Duration                   | `30s`                           | not negative                                                   |
| `misfire-threshold`                   | Duration                   | `30s`                           | not negative                                                   |
| `sync`                                | `declared-wins`, `create-only`, `off` | `declared-wins`      | one of the three                                               |
| `class-handlers.enabled`              | Boolean                    | `true`                          |                                                                |
| `class-handlers.instantiate-packages` | List of String             | empty                           | no blank entry                                                 |
| `class-handlers.negative-cache`       | Duration                   | `1m`                            | not negative                                                   |
| `housekeeping.interval`               | Duration                   | `1h`                            | positive                                                       |
| `housekeeping.retain-done`            | Duration                   | `2d`                            | not negative                                                   |
| `housekeeping.retain-runners`         | Duration                   | `1d`                            | not negative                                                   |
| `store.exposed.table-prefix`          | String                     | empty                           | the store's own prefix rule (letter, then up to 30 of `[A-Za-z0-9_]`) |
| `store.exposed.schema-mode`           | `none`, `validate`, `create` | `none`                        | one of the three                                               |
| `store.exposed.claim-strategy`        | `portable`, `skip-locked`  | `portable`                      | one of the two                                                 |
| `store.exposed.data-source-bean`      | String?                    | none                            | names an existing `DataSource` bean                            |
| `store.exposed.datasource.*`          | Spring `DataSourceProperties` | none (reuse the application's) | a dedicated pool when `url` is set                          |
| `metrics.enabled`                     | Boolean                    | `true`                          | only has an effect when Micrometer is on the classpath         |

## Handler names

| Source                      | Names registered                                  |
|-----------------------------|---------------------------------------------------|
| `Job` singleton bean `b`    | `b` and `class:` + user class name of the bean    |
| Class handler in stored data | resolved by `BeanJobFactory` (R7)                 |

Rule: no handler name may be registered twice (FR-013); the failure names the two beans.

## Sync modes

`declared-wins`, `create-only`, `off` map one to one to the engine's `SyncMode`; the engine applies them.
