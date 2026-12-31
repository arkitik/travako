# Data model

No table or column changes. What changes is who writes what.

## Schedule and params changes

| Row status | `updateSchedule` writes | `updateParams` writes |
|---|---|---|
| `WAITING`, `DONE`, `FAILED` | schedule, `next_fire_at`, `attempt = 0`, `version + 1`, status `WAITING` | params |
| `PAUSED` | the same, status stays `PAUSED` | params |
| `RUNNING`, schedule differs | schedule, `next_fire_at`, `attempt = 0` | params |
| `RUNNING`, same schedule | schedule | params |
| no row | nothing | nothing |

The start-up sync of a declaration without params writes every spec column but `params` on an existing row.

Both set `updated_at`. `last_fire_at` is cleared when the fire time moves onto it, as `upsertJob` does today.

## Pause transitions

| Event on a `RUNNING` row | No request | Pause requested |
|---|---|---|
| reclaim, deregister, register again | `WAITING` | `PAUSED`, flag cleared |
| `complete` (any outcome) | unchanged | unchanged (already applies it) |

A `complete` that leaves no next run keeps the row `DONE` or `FAILED` and clears the flag.

`next_fire_at` and `last_fire_at` are kept as today, so a resumed interrupted fire is not dropped by `Skip`.
Claim, pause and resume clear the flag.
