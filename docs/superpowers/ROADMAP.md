# Conduit for Android — Roadmap

Native Kotlin port of Hermes Conduit (iOS source: github.com/kaishi00/hermes-conduit; reference clone `/tmp/hc`).
Scope (user, 2026-12-01): the whole phone app. Only cuts: Apple Watch / Wear OS and CarPlay / Android Auto.

Each plan is written in full when its turn comes, against the real interfaces the earlier plans produced.
iOS size in brackets (Swift lines, views + services) to show weight; a Kotlin port runs smaller.

| # | Plan | Covers (iOS README "Chat", "Voice", "Tasks, bots and groups", "Your phone") | Depends on |
|---|------|------|------|
| 1 | Foundation and chat core | Sign-in (password), socket, sessions list, chat with streaming Markdown, tool steps, approvals, stop, profiles, reconnect | — |
| 2 | Chat complete | Attachments (photo/camera/file, `image.attach_bytes`), quote/react/copy, steer/queue, slash commands, clarify forms, branch/pin/archive/delete/Done, projects, context meter + compress, math/Mermaid/`::preview` HTML (WebView), rich cards: map/place/travel/media/contact/diff/review [~10k cards], offline cache, read sync, full-screen picture viewer | 1 |
| 3 | Notifications and pairing | Notifier plugin pairing (BIP39 words, E2E keys), approval/reply/failure notifications with actions, reply-from-notification. **Transport decision needed** (see below) | 2 |
| 4 | Voice | Live voice: Gemini Live, Qwen Live, GPT-Live, Grok Live, Local Live; echo cancellation + barge-in (`VOICE_COMMUNICATION` source, AEC); jobs by voice; photo mid-call; calls saved as chats; call bar; dictation (on-device/Hermes/own STT), wake phrase, Read Aloud [~40k] | 1 |
| 5 | Calls | Hermes calls you: self-managed `ConnectionService` (Telecom), ringtones per bot, auto-answer, speaker start, call a bot from the app | 3, 4 |
| 6 | Bots | Bots Home (portraits, categories, drag order, starter faces, animated avatars), Bot Chats, bot model/skills/tools/MCP setup, image generation, @mentions, bot screen (noVNC in WebView, takeover) [~21k] | 2 |
| 7 | Group chats and Multiplayer | Rooms, @mentions, room files, approvals, purpose/notes, lead bot, turn limit, linked rooms with friends' Conduits, invites [~21k] | 6 |
| 8 | Tasks, jobs, Pulse, files | Kanban board, scheduled jobs (run/edit/mute), Pulse cards, Artifacts browser + Saved, workspace/project folder browser and editor [~25k] | 2 |
| 9 | Phone features | Share sheet target, home-screen widgets (Glance), app shortcuts + Quick Settings tile + `conduit://new` deep links, Assistant app actions (Siri equivalent), location + place rules + travel times, Health Connect sync, phone tools, multiple / combined dashboards, OAuth browser sign-in, Cloudflare Access, app lock (biometric) | 3 |

Order: 1 → 2 → 3 in sequence (everything builds on them). After 2, plans 4, 6, 8 can run in parallel; 5 after 3+4; 7 after 6; 9 last.

## Open decision: push transport (blocks Plan 3 and Plan 5)

Today the notifier plugin sends pushes through the maintainer's relay (`push.milim.dev`, `relay/` in hermes-conduit-notifier), which only speaks Apple's APNs. Android options:
- **A. Foreground service keeps the WebSocket open** and posts local notifications. No server or Google changes; works for self-hosted today. Costs battery and shows a permanent notification; calls only ring while the service runs.
- **B. FCM through the relay.** Needs a Firebase project and FCM support added to the relay and plugin (upstream PRs to kaishi00, or self-host a forked relay). Reliable wake-ups and calls with the app closed.
- Recommended: A in Plan 3 (unblocks everything), B as a follow-up once the maintainer agrees.
