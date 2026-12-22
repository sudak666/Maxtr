# CLAUDE.md

Guidance for Claude Code (and, through AGENTS.md, other agents) in this repository. Only what every session needs is here; details live in `.claude/rules/` (index below).

## Operating conventions

- Respond to the user in Ukrainian in this repo's sessions.
- Keep chat replies short but readable: skip the play-by-play of routine steps, then give one summary of what changed, the PR or commit, and what is next. This does not shorten `CHANGELOG.md` entries or PR descriptions.
- **PWA scope: a laptop companion, not a second full app** (owner decision, 2026-11-02). Android (`./android-app`) is the full app. The PWA covers everyday edits from a laptop: add/edit transactions, history and balances, categories, budgets, recurring, shifts. Android-only on purpose: Monobank (a browser call is blocked by CORS), statement import, bank-notification suggestions, the widget, Premium. Do not port Android features to the PWA for parity. Hard rule both ways: the PWA must never damage data Android writes — keep unknown fields on writes, never write a reduced wallets or settings array (Android's Monobank code did exactly that until #714), keep the Firestore schema shared.
- **On Google Play, but no real users yet** (owner's statement, 2026-11-01): the only account is the owner's test account, and losing its data is acceptable. Prefer the right schema over backward compatibility, but keep Room `Migration`s so the owner's updates don't crash. Restore strict compatibility (older APKs, cached PWA, unknown fields surviving writes) before public promotion.
- Standing authorization to merge PRs and deploy (Hosting/Firestore rules/Cloud Functions) autonomously, without asking for confirmation each time, native Android work included. Still follow the deploy recipes below (clean `origin/main` worktree, etc.) and log every such action. Android CI does not build a minified R8 release, so for Android changes also get a successful local build first (`.claude/skills/verify/SKILL.md`).
- **Clean up your own branch after every merge**: once a PR is squash-merged, delete the local branch (`git branch -D`) and remove any scratch `git worktree` used for the deploy. Remote branch deletion is automatic for merged PRs (repo Settings → General → "Automatically delete head branches"). A branch left by a closed, unmerged PR stays: on this machine `git push origin --delete <branch>` works (2026-12-14), and the PR page can restore it. On Windows, `git worktree remove` can fail with «Filename too long»: delete the folder with PowerShell `Remove-Item -LiteralPath ('\\?\' + $path) -Recurse -Force`, then `git worktree prune`.
- **Agents are triggered manually by the account owner, one at a time.** Claude Code sessions use branches `claude/<slug>`. Fetch and check `git log origin/main` at the start, and rebase onto current `origin/main` before every new commit (`git rebase origin/main`), not just when GitHub flags a conflict: a branch built on a commit since squash-merged shows a false "dirty" `mergeable_state`. `git reset --soft origin/main` is only for a branch that has *already* been squash-merged, to start a follow-up commit; on a branch with unmerged commits it discards them. Rules for Codex PRs are in AGENTS.md.
- **`claude-deploy@maxtr-c238f.iam.gserviceaccount.com` holds `roles/resourcemanager.projectIamAdmin`** — it (and therefore any agent session deploying under it) can grant itself any IAM role on this project, up to and including Owner. Use narrowly and deliberately: only to grant the specific missing role a deploy actually 403'd on (verify via a live `getIamPolicy` call first), never to pre-provision broader access "just in case." Log every self-granted role in this file.
  - **Self-granted, still held**: `roles/recaptchaenterprise.admin` and `roles/firebaseappcheck.admin` (kept permanently for future App Check management — see the App Check section below).
- **Remote branches**: `origin` holds only `main` (cleaned 2026-09-27, and again 2026-12-14 when the leftovers of closed #961 and Dependabot #1055 were deleted). Check with `git ls-remote --heads origin` when tidying up.

## Session logging convention

**Every session that takes a real action — a deploy, an IAM/config change, a merged PR, a fix — must record it in `CHANGELOG.md` (or a more specific doc like `docs/audits/AUDIT_2026-11.md`) before ending the turn.** Follow the style already used throughout CHANGELOG.md: what was done, why, the exact commit/PR reference, and any gotcha hit — terse enough to skim, complete enough that a future session doesn't have to re-derive it from git log. Do this even for routine actions (a redeploy with "no changes detected", a docs-only PR). **`CHANGELOG.md` holds the current month only; older months are archived verbatim in `docs/changelog/YYYY-MM.md`** (split 2026-11-07; when a month ends, move its entries there and add the link at the top). **CHANGELOG.md is a working log, not curated documentation** — it's intentionally separate from this file so CLAUDE.md itself stays a lean, current reference. If a fact from the log becomes permanent/architectural (a new convention, a new module, a recurring gotcha), promote it into the relevant section of this file — don't leave it buried in the log.

## Project overview

**Rytm** (formerly "Xamss", then "Zminka" — renamed to Rytm 2026-07-16) is a personal tracker for work shifts, multi-currency finances and loans, Ukrainian-first (`uk`/`en`). Two clients share one Firebase backend (Auth, Firestore, Cloud Messaging, Cloud Functions): the native Android app in `./android-app` (`ua.rytm.app`, on Google Play closed testing) is the full app, and the PWA at the repo root (Firebase Hosting) is the laptop companion (see Operating conventions). Most of this file's PWA sections predate that split and still apply to the PWA. `index.html` holds the markup/CSS and loads four small classic (non-module) scripts plus the module graph; almost all app logic lives under `js/*.js`, loaded via `<script type="module" src="./js/app.js">` (see "`js/` module layout" below).

## Commands

- PWA: `npm ci`, then `npm run build && npm run typecheck && npm run lint`. Tests: `node tests/<name>.mjs`; the full list is in `.github/workflows/smoke-test.yml`.
- Android (`android-app/`): `./gradlew :app:compileDebugKotlin`, `testDebugUnitTest`, `:app:lintDebug :app:assembleQa`.
- What to run for which change: `.claude/skills/verify/SKILL.md`. What each test covers and how the Firebase stubs work: `.claude/rules/testing.md`.
- **Cloud Function deploy**: `cd functions && npm install && firebase deploy --only functions,firestore:rules` (Blaze plan required; see `SETUP.md` for one-time Console setup). **Cloud Functions run whatever was last deployed, not current git HEAD** — before writing "no functions changes this session," actually diff `functions/` against what's currently live (`git log <last-known-functions-deploy>..HEAD -- functions/`), don't reason from a commit message alone (this shipped a stale push-notification brand name for two days once — see CHANGELOG.md).
- **Hosting deploy**: `firebase deploy --only hosting --project maxtr-c238f` from a git worktree checked out at `origin/main`. `firebase.json`'s `hosting.predeploy` (`["npm install", "npm run build"]`) regenerates `dist/` automatically. Needs `roles/firebasehosting.admin` (separate IAM permission from the Functions deploy SA — expect a first-time 403). **GitHub Pages is also enabled** (Settings → Pages, `main`/root) and auto-deploys on push with no agent action — but the two mirrors diverge since the Vite adoption: `maxtr-c238f.web.app` serves the bundled `dist/`, `sudak666.github.io/Maxtr/` serves unbundled source. No tool available to an agent can flip Pages onto an Actions-based build — standing, known divergence.

## Layout
- `index.html` — markup, CSS, four classic `<script src>` tags plus `js/app.js` as the module-graph entry point (see "`index.html` script structure" below).
- `js/` — app logic, native ES modules (27 as of 2026-10) (no bundler needed for the source tree — browser resolves relative `import`s directly). See "`js/` module layout" below.
- `functions/` — separate Node 24 npm project (Cloud Functions v2, `firebase-admin`+`firebase-functions`), deployed independently.
- `firebase.json` / `firestore.rules` / `manifest.json` — Hosting, Firestore rules, PWA manifest.
- `sw.js` — the single service worker: PWA asset caching (network-first HTML, cache-first everything else) **and** FCM background push display, merged into one file because a scope can only have one active SW (there is no separate `firebase-messaging-sw.js` — don't recreate one). `FIREBASE_SDK_ASSETS` precaches the exact gstatic SDK URLs `index.html` statically imports (a static ES module import is all-or-nothing) — if the pinned SDK version in `index.html` changes, update this list and bump `CACHE_NAME`. `STATIC_ASSETS` lists every same-origin file needed for a cold offline start — add any new `js/*.js` file here too.
  **Review trap:** any PR that changes a file listed in `STATIC_ASSETS` or `FIREBASE_SDK_ASSETS` must include a root `sw.js` `CACHE_NAME` bump in the same commit/PR. Do not rely only on the `dist/` hash; already-installed PWA/TWA clients and the GitHub Pages mirror need the checked-in service worker byte to change.
- `privacy.html` / `terms.html` — standalone static pages, not part of the SPA.
- `docs/` — not shipped: `changelog/` (monthly log archive), `audits/` (all audit reports), `android/` (screen specs, QA matrix), `history/` (completed plans), `icons/` (Lucide and Material Symbols references), `store/` (Play listing assets). Index: `docs/README.md`.
- `SETUP.md` — manual, non-code Firebase Console setup (sign-in providers, authorized domains, VAPID key, GCP APIs). Keep in sync with new external dependencies.

## Where the details are

Claude Code loads these when it works with matching files. If a task needs one before any such file is opened (planning, review, a question), read it first. Code comments that cite a CLAUDE.md section by name mean the section with that name in one of these files.

| File | Sections |
|---|---|
| `.claude/rules/pwa.md` | `index.html` script structure and CSP, `js/` module layout, build tooling (Vite bundler), TypeScript adoption, Preact adoption, on-device AI category suggestion, receipt scanning, `subscription` field, Finance-tab widgets |
| `.claude/rules/design.md` | Brand palette, bottom nav, UI conventions, mobile UI redesign, glow/gradient audit |
| `.claude/rules/backend.md` | Firebase data model, multiple/shared profiles, permissions, push, Premium, AI month summary, cloud backups, App Check, Auth, notifications |
| `.claude/rules/android.md` | Sync write rules, theme and UI gotchas, live-device testing and perf, bank integrations, release notes, signing and Digital Asset Links |
| `.claude/rules/testing.md` | Every test and what it covers, CI jobs, stubbed Firebase SDK |
