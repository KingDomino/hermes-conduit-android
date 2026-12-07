# Handoff (2026-12-07)

Read first: `docs/superpowers/ROADMAP.md`, `docs/superpowers/TODO.md`, `docs/superpowers/plans/2026-12-01-plan2-chat-complete.md`, `docs/protocol/plan2.md`. iOS source to copy: `/tmp/hc` (re-clone github.com/kaishi00/hermes-conduit if gone).

## Rules (user's, non-negotiable)
- PORT, don't invent: copy iOS views/strings/flows (`/tmp/hc/Conduit/Views/`). Website screenshots in `docs/reference/ios/`.
- Free models only: `DS_MODELS=free ds -C ~/conduit-android "<brief>"` (or `ds-models list --free`). Never a paid model; never spend money. Numbered HARD RULES at top of each brief.
- Lead plans + reviews; executors edit/build/test. Gradle: `flock /tmp/conduit-gradle.lock ./gradlew ...` then `./gradlew --stop` (WSL memory).
- No secrets in repo/logs. Password only in `~/.hermes/conduit-login.txt`. Executors never read `.env` / `~/.hermes/auth.json`. No push/PR without asking.

## State
- Last commit `89e999b`: reconnect loop stops when saved login no longer works (routes to sign-in), Settings gear icon, iOS empty-state text. All tests green.
- Phone: wireless adb paired. Install: copy `app/build/outputs/apk/debug/app-debug.apk` to `/mnt/c/Users/redna/conduit-debug.apk`, then `/mnt/c/Users/redna/platform-tools/adb.exe install -r 'C:\Users\redna\conduit-debug.apk'`. Dashboard link: `adb.exe reverse tcp:9119 tcp:9119`. Kill WSL's own adb server first if adb.exe sees no device.
- Sign in on phone: `http://127.0.0.1:9119`, user `nick`. Not yet confirmed by user after the latest install.

## Next
1. User confirms sign-in + chat list on phone.
2. Optional: phonedriver (github.com/hridaya423/phonedriver) for opencode only, so free models do on-device checks. Awaiting user OK.
3. Resume Plan 2 at Task 2.1 (brief `.briefs/p2-t1.md`), free models, when the user says go.
4. Open decision for user: push transport A (foreground socket) or B (FCM relay); blocks Plans 3 and 5.
