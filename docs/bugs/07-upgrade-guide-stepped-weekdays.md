# Upgrade guide is wrong for stepped weekday ranges

- **Severity:** Low (documentation)
- **Status:** Ignored by the owner (2026-12-26): no current job uses these forms. Was: Open.

## What happens

The guide says `7-7`, `7-SUN` and `SUN-SUN`, also with a step, become every day. With a step they do not: `7-7/2` becomes `2,4,6,7`, which is what v3 ran.

## How to reproduce

Read section 5.

## Where

`docs/upgrade-v3-to-v4.md`, about line 209.

## Stack trace

None. Nothing throws; the result is just wrong.

## Suggested fix

Limit the sentence to the forms without a step.
