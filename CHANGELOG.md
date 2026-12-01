# Changelog

Working log, newest first. Older months are archived per month in `docs/changelog/`:

- [2026-11](docs/changelog/2026-11.md)
- [2026-10](docs/changelog/2026-10.md)
- [2026-09](docs/changelog/2026-09.md)
- [2026-08](docs/changelog/2026-08.md)
- [2026-07](docs/changelog/2026-07.md)

- **Functions audit unblocked (2026-12-01)** — `smoke` on #910 failed at «Audit Cloud Functions dependencies»: a new critical advisory in the transitive `cross-spawn` (plus a moderate `glob` one, GHSA-3g3m-2fjr-6pw4, via `firebase-admin` → `@google-cloud/firestore-api` → `google-gax` → `rimraf`). `npm audit fix` (no `--force`) bumped `cross-spawn` 7.0.6 → 7.1.2 in `functions/package-lock.json`; `npm audit --audit-level=high` passes; the remaining 6 moderates need upstream `google-gax` releases. `tests/unit`, `functions-sweep`, `functions-backup`, `functions-premium` green. Lockfile only. `cross-spawn` sits in the runtime tree (`google-gax` → `rimraf` → `glob` → `foreground-child`), though the functions never spawn through it; Functions are redeployed after merge so the live bundle carries the fixed version.
- **November archived (2026-12-01)** — owner: "Так, перенеси". All 2026-11 entries moved verbatim to `docs/changelog/2026-11.md` and linked above; this file now holds December only. Before that, checked the Codex work since vc72 (#900–#909, Android 2.15.3 / vc75): `main` CI green, unit tests, lint and `assembleDebug` green locally, earlier fixes (hidden debt payment sums, recurring cards) intact after #908's history-layout rollback. Open: dependabot #902 (vite) and #903 (Android group), not touched.
