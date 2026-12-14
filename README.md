# Rytm

A personal tracker for work shifts, multi-currency finances and loans, Ukrainian-first (`uk`/`en`).

- **Android app** (`./android-app`, package `ua.rytm.app`) is the full app: Kotlin + Jetpack Compose, Room as a local cache, Firebase sync. On Google Play in closed testing.
- **PWA** (repo root) is a laptop companion for everyday edits: transactions, history and balances, categories, budgets, recurring payments, shifts. Live at [maxtr-c238f.web.app](https://maxtr-c238f.web.app), mirrored unbundled on [GitHub Pages](https://sudak666.github.io/Maxtr/).
- **Backend**: Firebase Auth, Firestore, Cloud Messaging and Cloud Functions (`./functions`, Node 24): push sweep, daily backups, Premium checks, AI month summary, calendar feed, account deletion.

## Where to read

| What | Where |
|---|---|
| Architecture, conventions, deploy recipes | [`CLAUDE.md`](CLAUDE.md) |
| Current state and next steps | top of [`ANDROID_MIGRATION.md`](ANDROID_MIGRATION.md) |
| What shipped and why | [`CHANGELOG.md`](CHANGELOG.md) (current month), [`docs/changelog/`](docs/changelog/) (archive) |
| Firebase Console setup | [`SETUP.md`](SETUP.md) |
| Audits, specs, store assets, icon libraries | [`docs/`](docs/README.md) |

## Commands

```bash
npm ci && npm run build      # Vite bundle + static copy into dist/ (what Firebase Hosting serves)
npm run typecheck && npm run lint
node tests/<name>.mjs        # PWA tests; the full list runs in .github/workflows/smoke-test.yml
cd android-app && ./gradlew testDebugUnitTest assembleQa
```

Deploys go from a clean `origin/main` worktree: `firebase deploy --only hosting --project maxtr-c238f`, `firebase deploy --only functions,firestore:rules`. See `CLAUDE.md` before deploying.

## License

No license file yet: all rights reserved by default.
