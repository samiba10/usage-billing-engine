---
name: verify
description: Run the checks CI runs before saying a change is done; report real numbers.
---

# Verify a change

Never say "done", "fixed" or "passing" without running the matching checks in this session and reading
the output.

## Pick the checks by what changed

| Changed | Run |
|---|---|
| Any Java code, `pom.xml`, migrations | `mvn -B -ntp verify` (all tests + JaCoCo) |
| One test class while iterating | `mvn -B -ntp -Dtest=<Class> test` (then the full `verify` before done) |
| `Dockerfile`, `docker-compose.yml` | `docker compose build` (and `docker compose up --build -d` + `curl -sf localhost:8080/actuator/health` if it can run here) |
| `docs/`, `mkdocs.yml` | `mkdocs build --strict` |
| Money, rating, invoicing | also run the `money-review` checklist |

These mirror `.github/workflows/ci.yml`. If CI changes, update this table.

**Docker must be running**: integration tests start PostgreSQL 16 through Testcontainers. Check with
`docker info >/dev/null && echo ok` before `verify`.

## Report
- Test counts and failures straight from the Surefire summary (`Tests run: N, Failures: F, Errors: E, Skipped: S`).
- Line coverage from JaCoCo (`target/site/jacoco/index.html`, "Total" row) when it changed.
- If a number in `docs/` or the README changed, update it in the same commit (`docs-sync`).
- If a check cannot run here (no Docker, no network), name exactly which check was skipped. Never guess its result.
