---
name: ship-pr
description: Take a verified change from branch to PR on samiba10/usage-billing-engine.
---

# Ship a PR

1. **Branch** from an up-to-date `main`: `<type>/<topic>`, e.g. `feat/rating-engine`, `fix/ingestion-duplicates`, `docs/architecture`.
2. **Verify** with the `verify` skill. Do not continue on red.
3. **Docs** with the `docs-sync` skill: `docs/changelog.md` row plus every doc the change touches, in the same commit.
4. **Commit** with a conventional message, module as scope: `<type>(<module>): <what>`, e.g. `feat(rating): tiered pricing per segment`.
5. **Push**: `git push -u origin <branch>`.
6. **Open the PR**:
   ```bash
   gh pr create --base main --title "<type>(<module>): <what>" --body-file <file>
   ```
   If `gh pr create` fails, fall back to the REST API:
   ```bash
   gh api repos/samiba10/usage-billing-engine/pulls -f title="..." -f head="<branch>" -f base=main -f body="$(cat <file>)"
   ```
   PR body sections:
   - **What and why** - the change and the reason, linked to the plan task.
   - **How it was verified** - commands run and real results (test counts, coverage).
   - **Docs touched** - the files updated.
7. **Explain to Sami in Hebrew** what the PR does and what the next step is.

Never merge unless Sami asks. Sami reviews and squash-merges.
