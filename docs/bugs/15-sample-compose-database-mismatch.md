# Sample: docker-compose does not match application.yml

- **Severity:** Low (sample only)
- **Status:** Fixed (2026-12-26): the compose file uses `arkitik_travako`. Not run.

## What happens

`application.yml` defaults to database and user `arkitik_travako`; `docker-compose.yml` creates `travako`.

## How to reproduce

Start the compose database, then the sample with default settings. It cannot log in.

## Where

`samples/travako-sample-spring/docker-compose.yml`.

## Stack trace

None captured (not run).

## Suggested fix

Use the same names in both.
