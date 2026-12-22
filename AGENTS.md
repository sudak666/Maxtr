# AGENTS.md

Instructions for Codex (and any other coding agent) working in this repo.

**The single source of truth is [`CLAUDE.md`](CLAUDE.md)** — read it in full
before doing anything, then the files in `.claude/rules/` that match your task
(CLAUDE.md ends with their index; only Claude Code loads them by itself).
Everything there (operating conventions, deploy
recipes, the CHANGELOG.md logging rule, architecture, tests, the Android app
under `android-app/`, live-device testing) applies to you exactly as written;
where it says "Claude session", read "agent session".

Then read the top "Session checkpoint" of [`ANDROID_MIGRATION.md`](ANDROID_MIGRATION.md)
for the current state of the native Android app.

Do not keep a separate copy of those instructions here — a converted copy
went stale within weeks (2026-08-22 → 2026-09-27) and was removed.

## Codex and Claude sessions

Codex last worked here 2026-07-22. If it returns, this applies (moved from CLAUDE.md, 2026-12-22):

- **Agents are triggered manually by the account owner, one at a time.** Claude Code sessions use branches `claude/<slug>`. Codex (branches `<hash>-codex/…`, its own PRs) last worked here 2026-07-22; if it returns, the rest of this bullet applies. Division of labor: **Codex writes feature/review PRs; a Claude session reviews them, fixes CI failures and real review findings, merges, deploys, and logs in CHANGELOG.md.** Push CI/review fixes directly to the Codex PR's own branch, don't open a competing PR. Because triggers are manual/one-at-a-time there's no real race condition, but each session inherits whatever `main` looked like when it was last invoked — **always re-fetch and check `git log origin/main` fresh at the start of any multi-agent-adjacent task.** **Rebase onto current `origin/main` before every new commit** (`git rebase origin/main`), not just when GitHub flags a conflict — a branch built on a commit since squash-merged shows a false "dirty" `mergeable_state`. `git reset --soft origin/main` is for a different, narrower case: only once a session's own branch has *already* been squash-merged and the session wants to start a fresh follow-up commit from a clean base — using it on a branch with real unmerged commits discards them instead of replaying them.
