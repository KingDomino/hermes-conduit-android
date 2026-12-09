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
- Not ported yet: bot pictures (`has_avatar`, `profiles.get_asset`), status line/needs-you badges, drag reorder + synced order (`bots.order`), category management/folding, pin/hide/delete menu, New Bot + editor, model/skills/tools/MCP setup, @mentions, image generation, bot screen (noVNC), bot directory, group chats beyond the first slice (Plan 7).

## Group chats (Plan 7, first slice — UNCOMPILED, needs a PC build)
- Done: `proto/Groups.kt` (wire models + decoders), `data/GroupRoomLogic.kt` (log replay, send outbox, transcript rows, member pills, @mentions + room handles), `data/GroupsApi.kt` (`groups.capabilities/list/create/state/log/send/stop/disband/rename/approve`), `data/GroupRoomSession.kt` (3 s polling room), `ui/GroupChatsScreen.kt` (rooms list, New Group Chat from 2-6 bots, room transcript, @ suggestions, Stop, approvals, Disband). Opened from the "Group Chats" button on the Bots tab. Logic tests: `data/GroupRoomTest.kt` (18 pass in a JVM scratch project; Compose files not compiled).
- Not ported: room files/attachments, drafts + invites, linked rooms (Links), lead bot / routing picker and purpose/notes sheet (`groups.context`), turn limit + Continue, rename UI, per-room pictures, room copies, combined rooms, read-aloud, notifications for rooms, rooms on Bots Home tiles + talking rings.

## Calls from Hermes (Plan 5, first slice — UNCOMPILED, needs a PC build)
- Done: `proto/HermesCalls.kt` (call request, host call settings/status, test-call result, outcome report, iOS copy), `data/HermesCallsApi.kt` (`/calls`, `/calls/test`, `/calls/presence`, `/calls/outcomes` over `Connection.dashboardPluginRequest`), `data/HermesCallPrefs.kt` (this phone's ring-like-a-call, ringtone for all / per bot, Answer automatically per bot, Start on the speaker), `data/CallsSettingsModel.kt` (draft + debounced save + revert + test call), `calls/CallPlan.kt`, `calls/IncomingCalls.kt` + `CallActionReceiver.kt` (a verified `call.requested` push rings as a high-priority CallStyle notification with full-screen intent, per-tone channel, Answer opens the call's chat, Decline/unanswered after 45 s is told to the host, late push becomes "Missed call from …"), `ui/CallsSettingsScreen.kt` (Settings > Calls from Hermes). 29 logic tests passed in a JVM scratch project; the Android files (`IncomingCalls`, `CallActionReceiver`, `CallsSettingsScreen`, `PushNotifier`/`MainActivity`/`SessionsScreen`/manifest edits) were NOT compiled.
- Not a Telecom `ConnectionService`: the call is a notification, so no car/Bluetooth hand-off or call log. Revisit once live voice (Plan 4) exists; a self-managed ConnectionService would answer into the voice call.
- Answer opens the chat; "Start on the speaker" and `setPresence` are stored/ready but need live voice. "Answer automatically" starts MainActivity from an alarm, which Android may refuse in the background (the call then keeps ringing): check on a phone.
- Check on a phone: full-screen intent permission on Android 14+ (`USE_FULL_SCREEN_INTENT` is user-grantable), channel per ringtone, test call from Settings, Do Not Disturb behaviour.
- Not ported: "Don't call me while I'm at" (needs Plan 9 locations), "Have Hermes watch for this" (prefilled chat), Focus contact row, call-waiting, calls about approvals answered by voice, watches (`/calls/watches`, live-voice only), Wear OS.
