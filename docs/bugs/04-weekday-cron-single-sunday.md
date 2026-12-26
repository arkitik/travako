# Migration: a single Sunday with a step runs on the wrong days

- **Severity:** High
- **Status:** Ignored by the owner (2026-12-26): no current job uses these forms. Was: Open, in the **uncommitted** working tree. Introduced by the last fix. The test cases for these forms were removed at the owner's request.

## What happens

`SUN/2` (Sunday only on v3) migrates to `2,4,6,7`; `7/1` and `SUN,*/2` become every day. QC counted 4,602 of 75,395 accepted expressions running on other days.

QC (010): no step is needed either. `SAT-SUN,SUN` and `SAT-SUN,7` migrate to every day, although v3 ran Saturday and Sunday.

## How to reproduce

Migrate a v3 job with the cron `0 0 9 * * SUN/2`, or run `CronRewriteTest` and `ScheduleConverterTest`.

## Where

`travako-liquibase/src/main/kotlin/io/arkitik/travako/liquibase/CronRewrite.kt:59`.

## Stack trace

None captured. The failures are test assertions (for example `SUN/2` expected `7`, got `2,4,6,7`).

## Suggested fix

Verified by QC on a copy (liquibase 168 of 168, no expression differs):

```kotlin
val start = if (min == SUNDAY && '-' in text) 0 else min
```
