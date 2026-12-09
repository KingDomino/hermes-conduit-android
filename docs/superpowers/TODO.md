# Waiting on the user

- [ ] **Phone test, off-cable:** install Tailscale on the Xperia (same account), scan the `tools/conduit-pair` QR, sign in to https://sufeipo.tail9cc8f.ts.net:9443 (user `nick`, password in `~/.hermes/conduit-login.txt`).
- [ ] **Re-run the link-cut test** on the new build (Reconnecting banner, no jump to top, Stop stays while Hermes writes).
- [ ] **Push transport decision** (ROADMAP "Open decision") — blocks Plan 3 (notifications) and Plan 5 (calls).

# Notes
- Hermes web UI on the PC now needs the same login (public_url set). Undo: restore `~/.hermes/config.yaml.bak-conduit-*`, `tailscale serve --https=9443 off`.

# Paused 2026-12-01 (user: "pause for now")
- Done and committed: Plan 1, live fixes, QR pairing, Plan 2 research (docs/protocol/plan2.md), iOS reskin, rich rendering (175 tests green).
- Resume at **Plan 2 Task 2.1** — brief ready at `.briefs/p2-t1.md` (stopped before it changed any file). Then 2.2 → 2.4 → 2.7 → 2.8, and 2.6 → 2.3.
- Free-model quota was nearly spent: seaglass, hy4, beam (opencode) and deepseek-free hit limits; opencode-go/beam-free, iceman, nemotron, flint still worked.
- The new APK (reskin) is not on the phone yet.

## Settings pages (2026-12-08, written in a cloud sandbox, never built)
- Done in `SettingsInfoScreens.kt`: Help & privacy, Connection (status, Reconnect, Sign Out), Saved Dashboards (the one saved dashboard, Remove Dashboard).
- Still "Coming soon": the device-only Chat sections (text size, font style, keyboard, long replies, attachment limit, takeover, step summaries, reply speed, cron reports, haptics).

## Models, Skills & tools, Appearance, Connection Setup (2026-12-09, written in a cloud sandbox, NOT built on a phone)
- Branch `claude/project-thread-nm1aif`. The data layer (`ModelDefaults.kt`, `Capabilities.kt`, `ProfileConfigApi`) and its tests were compiled and run on the JVM in a scratch project (55 tests green); the Compose screens and `ConduitTheme` were not compiled. Build first, fix, then phone-test.
- Models & providers: `ProfileSettingsPage.MODEL` (Speed & limits fields) + `ModelDefaultsSection` (provider/model/reasoning menus, Save). Not built: fallback models, helper models, image generation, Ultrafast choice, iOS's chooser page.
- Skills & tools: `CapabilitiesScreen` with Skills and Tools tabs (search, category, sort, switches). Not built: Skill Hub/updates, detail pages, bulk switches, Connectors, Plugins.
- Appearance: Theme (Dark/Light/System) and Accent color (6 presets). `ConduitColors` is now dynamic (reads `AppearanceSettings`). About 178 hardcoded `Color.White`/`Color(0xFF…)` remain, mostly inside chat bubbles and cards: check Light mode screen by screen. `Color.White.copy(alpha)` surfaces in chrome files were switched to `ConduitColors.overlay(alpha)`. Not built: custom accent color, avatar shape, moving background (the Android backdrop has no drift), app language, app icon, tabs, sessions bar, chat voice button, layout.
- Connection Setup: the three reach-Hermes checklists (iOS strings), Test Connection, Change Connection (signs out). iOS's step-by-step assistant is not built.
# Plan 4 (Voice) — dictation slice, written in the cloud and NOT yet built
- Branch `claude/project-thread-adaer5`: composer mic dictation (Android `SpeechRecognizer`), Stop/Cancel/Done button in Send's slot, custom words, Settings > Voice page. Needs a PC build + phone test.
- Not ported yet: Hermes STT engine, voice message engine, wake phrase, Read Aloud, live voice (gold button, still "Coming soon"), call bar, saved calls.

## Plan 6 (Bots) — Bots Home slice, written in the cloud and NOT yet built
- Branch `claude/project-thread-lsaspz`. The Bots tab is now Bots Home: roster from `profiles.list` (`proto/Bots.kt`), starter faces drawn in Compose, grid/list switch, search (3+ bots), category headings (`sectionId`/`sectionName` in ui_meta), tap opens the bot's Bot Chat (`data/BotChatOpener.kt`: lookup by title, create only on confirmed absence, adopt on title collision).
- JVM-only logic (`Bots.kt`, `BotOrder`, `BotCategories`, `BotSearch`, `BotChatOpener`) compiled and 25 tests passed in a scratch JVM project. NOT compiled: `BotsScreen.kt`, `BotsViewModel.kt`, the `Connection`/`ConduitConnection` additions, the SessionsScreen wiring. PC build needed.
- Not ported yet: bot pictures (`has_avatar`, `profiles.get_asset`), status line/needs-you badges, drag reorder + synced order (`bots.order`), category management/folding, pin/hide/delete menu, New Bot + editor, model/skills/tools/MCP setup, @mentions, image generation, bot screen (noVNC), bot directory, group chats (Plan 7).

## App language (2026-12-09, written in a cloud sandbox, NOT built)
- Settings > Appearance > **App language**: System Default plus the 14 languages iOS ships (English, Deutsch, Español, Français, Bahasa Indonesia, Italiano, 日本語, 한국어, Polski, Português (Brasil), Русский, Türkçe, 简体中文, 繁體中文), each in its own name, as iOS. A pick recreates the Activity. Stored in its own prefs (`conduit.language`), applied in `MainActivity.attachBaseContext` and `ConduitApp.onCreate` (`ui/AppLanguageController.kt`); no AppCompat needed.
- Words: the iOS String Catalogs' translations, copied (nothing machine-translated) into `res/values*/l10n_strings.xml` (813 strings × 13 languages) by `python3 tools/l10n/l10n.py gen --ios <hermes-conduit checkout>`. Like iOS the English text is the key: `tr("Pinned")`, `trf("Next run %s", x)` (`data/AppStrings.kt`) look up resource `l_<sha1 of the English>`; no match returns the English. 716 literals in `ui/` were wrapped by `l10n.py wrap` (one-off codemod; do not run twice). **Review the diff:** a wrapped string that is also compared or stored as an id would break.
- Dates: `formattingLocale()` (PR 21's English-only rule) now follows the App language, else the phone's locale when Conduit ships it, else English (iOS `AppLanguage.formattingLocale`). `Locale.getDefault()` is also set to the pick, so the other date formats follow it.
- Pure logic (`AppLanguage.kt`, `AppStrings.kt`, `AppLanguageTest`) compiled and passed on a JVM scratch project. NOT compiled: the Compose picker, `AppLanguageController`, the 716 edited call sites.
- **Build, then check:** the picker row, a Chinese (繁體) pass over Chats / Settings / Scheduled jobs, `values-b+zh+Hant` resolving on a device, Android 13+ system language settings listing the app (`locales_config.xml`).
- Left in English (see `L10N-untranslated.md`): strings iOS doesn't have (Android wording), strings built once at launch (top-level `val`s, enums), and everything in `data/` (cron schedule sentences such as "Every 5 minutes", error text, settings page labels in `ProfileSettings.kt` are translated where drawn via `Text(tr(field.label))`, but sentences built with plurals are not: iOS uses plural variations the codemod skips). Also still English-shaped: message timestamps (`h:mm a`), the Scheduled "once" input format.
- Not ported yet: bot pictures (`has_avatar`, `profiles.get_asset`), status line/needs-you badges, drag reorder + synced order (`bots.order`), category management/folding, pin/hide/delete menu, New Bot + editor, model/skills/tools/MCP setup, @mentions, image generation, bot screen (noVNC), bot directory, group chats beyond the first slice (Plan 7).

## Group chats (Plan 7, first slice — UNCOMPILED, needs a PC build)
- Done: `proto/Groups.kt` (wire models + decoders), `data/GroupRoomLogic.kt` (log replay, send outbox, transcript rows, member pills, @mentions + room handles), `data/GroupsApi.kt` (`groups.capabilities/list/create/state/log/send/stop/disband/rename/approve`), `data/GroupRoomSession.kt` (3 s polling room), `ui/GroupChatsScreen.kt` (rooms list, New Group Chat from 2-6 bots, room transcript, @ suggestions, Stop, approvals, Disband). Opened from the "Group Chats" button on the Bots tab. Logic tests: `data/GroupRoomTest.kt` (18 pass in a JVM scratch project; Compose files not compiled).
- Not ported: room files/attachments, drafts + invites, linked rooms (Links), lead bot / routing picker and purpose/notes sheet (`groups.context`), turn limit + Continue, rename UI, per-room pictures, room copies, combined rooms, read-aloud, notifications for rooms, rooms on Bots Home tiles + talking rings.
