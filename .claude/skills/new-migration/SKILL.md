---
name: new-migration
description: Add a database change safely.
---

# New migration

1. **Append only.** Add the next `src/main/resources/db/migration/V<n>__<snake_desc>.sql`. Never edit a
   migration that is merged to `main`; fix it with a new one.
2. **Types.**
   - Money (cents) and unit prices (micros): `bigint`.
   - Quantities: `bigint`, with `check (quantity >= 0)` where it applies.
   - Instants: `timestamptz` (UTC).
3. **Indexes.** Add the indexes the new queries need, and name the query each one serves in a SQL comment.
4. **Verify.** `mvn -B -ntp verify` - Testcontainers applies every migration from scratch on PostgreSQL 16.
5. **Docs.** Update the ERD in `docs/architecture.md` (Mermaid) and add the `docs/changelog.md` row.
