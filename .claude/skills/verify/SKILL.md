---
name: verify
description: Verify recipe for this repo (Rytm)
---

# Verify recipe for this repo (Rytm)

Rewritten 2026-12-14 for the owner's Windows machine; the old cloud-sandbox recipe (`/opt/...` paths, `python3 -m http.server`, hand-written stubs) is in git history. Verify on the real runtime surface of what changed, not only with `node --check`.

## PWA (`index.html`, `js/`, `sw.js`, `functions/`)

1. `npm ci` (and `npm ci` in `functions/` if you touch it or run `typecheck`: it needs `google-auth-library` from there), then `npm run build && npm run typecheck && npm run lint`.
2. Run the tests that cover the change, plus `smoke` and `csp-handlers`: `node tests/<name>.mjs`. The full list is in `.github/workflows/smoke-test.yml`; each file starts its own server and stubs the Firebase SDK with `page.route()`.
3. For a flow no test covers, copy the closest `tests/*.mjs` as a template. Keep its full `STUB_FIRESTORE` block, including the `undefined`-field check (`.claude/rules/testing.md` explains why), and assert zero `console.error` calls, not only zero page errors. Reach module internals through `window.__RYTM_TEST_HOOKS__`, never a dynamic `import('./js/...')`, so the test also runs against `dist/`.
4. Run a new test against `dist/` too: CI's `dist-smoke` job copies tests there. It must not import files that only exist in the source tree.
5. Functions: `node tests/functions-sweep.mjs`, `node tests/unit.mjs`, and `tests/functions-*.mjs` for the module you changed.

## Android (`android-app/`)

1. `./gradlew :app:compileDebugKotlin`, then the unit tests for the area (`testDebugUnitTest --tests '...'`), and before a merge the full `testDebugUnitTest`. Robolectric Room tests fail locally on this machine (Smart App Control), so CI decides those.
2. `./gradlew :app:lintDebug :app:assembleQa` (R8 like release).
3. On the owner's A51 (wireless adb; see `.claude/rules/android.md` "Native Android — live-device testing" and the agent memory): install the QA APK next to the Play app, check that no call is active and that the QA app is in focus before every tap, take screenshots or `uiautomator dump`, save nothing (QA shares the owner's live data), and never run `connectedAndroidTest` with the phone attached.

## Then

Say what was verified and what was not, for example a state the owner's data can't show or a device you don't have.
