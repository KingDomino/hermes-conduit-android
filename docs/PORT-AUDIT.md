# Port audit: Android vs iOS Conduit (2026-12-09, master 466893f)

Read-only code audit. Sources: the Android code, `docs/superpowers/TODO.md` (each slice's own "Not ported" list), and ROADMAP. The iOS checkout was **not** available in this sandbox, so iOS behaviour is taken from those notes and from the iOS file references in Kotlin comments; nothing here was built or run. Pulse, Artifacts and the file browser are being ported elsewhere and are left out. "Unbuilt" means the Compose code was written without an Android SDK, so any screen below may also be broken at compile or run time until the PC build.

Legend: **Missing** (no code), **Partial** (works, iOS has more), **Risky** (exists but unverified or has a known weak spot).

## P1: gaps people will hit daily

| Area | Gap | Status |
|---|---|---|
| Chat menu | "Artifacts", "Change Folder…", Bot's Screen entry point from the chat, and "Gateway" call `comingSoon()` (`ChatScreen.kt` ~571-613). Artifacts and Folder are covered by the other thread; Gateway is not. | Missing |
| Message menu | **Branch**, **Retry**, **Pin reply** are menu items that only show "Coming soon" (`MessageActions.kt` 262-266, 443). Retry and Branch are everyday actions on iOS. | Missing |
| Chats list | **Folders** header button is "Coming soon" (`SessionsScreen.kt` 532). iOS project extras: search within projects, sort, rename/delete project, New conversation inside a project. | Missing / Partial |
| Settings > Chat | The device-only sections are absent: text size, font style, keyboard, long replies, attachment limit, takeover, step summaries, cron reports, haptics. Only the host-side Chat fields and Reply speed exist. | Missing |
| Push / notifications | Pairing, E2E, approval/reply actions exist, but delivery depends on the push transport decision (foreground socket vs FCM via relay). Relay speaks APNs; no FCM path confirmed. Without it, closed-app approvals, replies and calls do not arrive. | Risky (open decision) |
| Calls | Calls arrive as a notification, not a Telecom `ConnectionService` (no car/Bluetooth hand-off, no call log). Needs `USE_FULL_SCREEN_INTENT`, which Play restricts. "Answer automatically" from the background may be blocked by Android 12+ rules. | Partial / Risky |
| Build state | Most of Plans 2.6 onward (cards, voice, bots, groups, Skill Hub, location/health, Bot Screen, widgets, languages) was merged **uncompiled**. The first PC build will probably surface compile errors across `ui/` and `voice/`. | Risky |

## P2: feature areas, partly built

**Tasks board** (`TasksScreen.kt`): columns, card detail with moves, comments, delete, New task exist. Missing: board editor, bulk actions, the other detail panels (iOS `KanbanView`).

**Scheduled jobs** (`ScheduledJobsScreen.kt`): list, detail, run now, pause/resume, editor, delete exist. Missing: pinning, From a blueprint, Show runs in Chats, notify and "let the bot act" switches, per-job Model page, Advanced card (script, run mode, change monitor, skills, continuity), profile-zone label.

**Bots**: Home, pictures, editor, menu, reorder, drag, categories, directory, status pills, @mentions, Bot Screen exist. Missing: animated avatars (GIF/video/Bring to Life/generated), MCP setup flows (catalog, keys, OAuth, Add Server), Conduit plugin switch, Work and Folder rows, hidden-bot restore, Info overview sheet, reasoning picker on Edit Bot, "Mention a Bot" in the + menu, `groups.order` sync. Bot Screen: install with sudo, image switch, pinch zoom; its menu entry always shows.

**Groups / rooms**: list, create, transcript, settings sheet, turn limit, files, invites exist. Missing: inviter-side drafts, linked rooms with friends' Conduits, per-room pictures, room copies, combined rooms, room notifications, read-aloud queue, rooms on Bots Home tiles with talking rings, `groups.attachment.upload` and reading room pictures back.

**Voice**: Classic, Gemini/Qwen/Grok Live, dictation, Read Aloud, wake phrase, push to talk exist. Missing: **GPT-Live** (needs WebRTC), **Local Live**, `speak-stream`, live-call tools (jobs, approvals and questions by voice, Show on Screen, find/open/read chat, recall memory, web search), photos on a call, provider consent screen, live style settings, call saves and the call bar, Keep listening when locked, barge-in over the speaker, voice messages (hold-to-record bar), lock-screen Now Playing / media session for Read Aloud, group-room read-aloud. Risk: the wake loop restarts `SpeechRecognizer` every few seconds (beeps, battery).

**Models / Skills & tools**: Models, fallback, helper models, Skill Hub, Connectors, Plugins exist. Missing: skill/toolset detail pages, bulk Turn All On/Off, connector editor, OAuth sign-in, Add Server by hand, plugin settings and catalog detail, Hosted apps, Background review switch, image generation model, Ultrafast choice, iOS chooser page.

**Appearance**: theme, accent (presets + custom), avatar shape, language exist. Missing (V2 shell dependent): Tabs/Edit Tabs, Main button, Sessions bar, Chat voice button, Project chats, Layout, window background, moving background. App icon choice is deliberately skipped (creator art). Light mode is unverified (~178 hardcoded colours; check ReviewCard, InfoCardViews).

**Connection / sign-in**: password, QR, `conduit://connect`, biometric lock, saved dashboards exist. Missing: browser/OAuth sign-in, **Cloudflare Access**, combined dashboards, Pair a Computer, Last used marker; setup assistant lacks the address form, staged test, review, Repair mode, TLS pages.

## P3: phone features

- **Widgets/shortcuts/share**: launcher widget (open/New Chat/Talk), shortcuts, share target done. Missing: pick an existing chat when sharing, Sort it out / Remember it, widget workspace labels and resume-last-chat title, Bots/Pulse/Usage widgets, Quick Settings tile, `conduit://new` link, Assistant App Actions, Live Activity equivalent, Focus filter.
- **Location**: foreground fix only. Missing: background layer (arrive/leave, visits, significant moves; needs `ACCESS_BACKGROUND_LOCATION` and a Play declaration), agent on-demand locate, maps and navigation tools, address search in the place editor, voice readers, Pulse spots. Sealed upload was checked only against an in-test host, not the real notifier.
- **Health**: Health Connect groups done. Missing: HealthKit-only groups/metrics, detailed raw readings, logged records, cycle days, background sync, read log, `/voice-tools` reads. `health-connect-client` 1.1.0 version is from memory; first sync walks the full history.
- **Rich cards / notifications**: iOS notification for the info-card countdown is not ported.
- **Wear OS / Android Auto**: out of scope by the person's decision.

## P4: polish and localisation

- Strings with no iOS entry stay English (`docs/superpowers/L10N-untranslated.md`); message timestamps and the Scheduled "once" input are English-shaped. New UI code must use `tr()`.
- 716+ call sites were rewritten by a codemod: a wrapped string that is also compared or stored as an id would break. Worth a review pass at build time.
- Per-reply tokens/sec switch and iOS project extras were listed as open in earlier notes; re-check whether they landed.

## Suggested order

1. PC build of master and fix compile errors; phone-check the unbuilt slices (nothing below matters until this is green).
2. Message menu: Retry, Branch, Pin reply.
3. Settings > Chat device-only sections.
4. Push transport decision, then closed-app notifications and calls.
5. Chats Folders button and project extras.
6. Tasks board editor and Scheduled-job extras.
7. Voice call tools and GPT-Live; connector OAuth; Cloudflare Access.
