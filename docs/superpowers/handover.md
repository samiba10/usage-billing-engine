# Handover: moving the billing engine build to Claude Code (Mac)

Written 9 Dec 2026. Why: the cloud chat session cannot download Java dependencies (Maven Central is
blocked there), and the tests need Docker. The build runs in Claude Code on Sami's Intel MacBook Pro.

## Where things stand

| What | State |
|---|---|
| `samiba10/usage-billing-engine` | public; `main` has the approved design and Plan 1 - no code yet |
| Design (approved 9 Dec) | `docs/superpowers/specs/2026-12-09-usage-billing-engine-design.md` |
| Plan 1 - billing core | `docs/superpowers/plans/2026-12-09-billing-core.md` - Task 0 (CLAUDE.md + 6 skills) then Tasks 1-10 |
| Plan 2 - dashboard, simulator, benchmarks, deploy | not written yet; write it after Plan 1 ships |
| Execution method | **not chosen yet** - recommendation: native (one session, task by task, one PR per task, whole-branch review at the end) |
| `samiba10/grand-hotel-booking` | PR #30 (CLAUDE.md + skills) open, not merged; polish backlog in the Claude project doc `claude/portfolio-polish-grand-hotel.md` - parked until the billing core is done |

## One-time setup on the Mac

```bash
# 1. Tools (Homebrew)
brew install openjdk@21 maven gh git
sudo ln -sfn "$(brew --prefix)/opt/openjdk@21/libexec/openjdk.jdk" /Library/Java/JavaVirtualMachines/openjdk-21.jdk
java -version        # 21.x
mvn -v               # 3.9+

# 2. Docker Desktop (Intel build) - must be running: Testcontainers starts PostgreSQL for the tests
docker info >/dev/null && echo "docker ok"

# 3. GitHub CLI login (for PRs)
gh auth login

# 4. Claude Code (native installer; or: brew install --cask claude-code)
curl -fsSL https://claude.ai/install.sh | bash
claude --version

# 5. The repo
mkdir -p ~/dev && cd ~/dev
git clone https://github.com/samiba10/usage-billing-engine.git
cd usage-billing-engine
claude
```

Optional: install the `superpowers` plugin in Claude Code (`/plugin`) - the plan's header names its
`executing-plans` skill. Without it, Claude Code can still follow the plan task by task.

Later (Plan 2): Node 20+ for the dashboard (`brew install node@20`).

## First prompt to paste in Claude Code

> Read `docs/superpowers/handover.md`, the design spec and the plan in `docs/superpowers/`.
> Execute Plan 1 natively, task by task, starting with Task 0 (CLAUDE.md and the skills).
> Explain each step to me in Hebrew; code, commits and docs in English.
> After each task: run the checks, update the docs, open a PR (Task 0 goes straight to `main`,
> as the plan says), and stop so I can review and merge before you start the next task.

## How each task runs

Task 0 is docs only and is committed straight to `main` (the repo has no CI yet); Tasks 1-10 follow
these steps, one PR each.

1. Branch from `main` (`<type>/<topic>`).
2. Tests first, with the exact values from the plan; watch them fail.
3. Implement; `mvn -B -ntp verify` green (Docker running).
4. `money-review` on any money change; docs updated in the same commit (`docs-sync`).
5. PR with what/why, how it was verified, docs touched. Sami reviews and squash-merges.
6. Next task.

## Rules to carry over

- Dates stay truthful: no backdating, no history rewriting.
- Money: integer cents; unit prices in micro-dollars; round once per line, half away from zero.
- Finalized invoices never change; corrections are adjustment documents.
- Numbers in README/docs only from real runs.
- Explanations in Hebrew; everything in the repo in English.

## After Plan 1

1. Ask Claude Code to write Plan 2 from the spec (dashboard, simulator, k6 benchmarks, Railway deploy,
   demo video, case-study README).
2. Return to the Grand Hotel polish backlog (merge PR #30 first).
3. Add both projects to the CV under "Independent projects, Aug 2026-present" (this Claude project).
