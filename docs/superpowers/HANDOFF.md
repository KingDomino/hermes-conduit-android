# Handoff (2026-12-08, ~12:15)

Read first: ROADMAP.md, plans/2026-12-01-plan2-chat-complete.md, docs/protocol/plan2.md.
iOS source: /tmp/hc (gone after a reboot: `git clone --depth 1 https://github.com/kaishi00/hermes-conduit /tmp/hc`).

## User's rules
- PORT, don't invent: match iOS layout, strings, flows AND icons (own outline vectors, no Apple art).
- Lead plans/reviews; executor does edits: `DS_MODELS=opencode-go/deepseek-v4.1-flash ds -C ~/conduit-android` (this is DeepSeek V4.1 Flash 1017). Never OpenRouter.
- Commit + push reviewed work without asking. Phone checks: never send/delete/sign out; no port forwards.

## State
- Last good commit 4de8a90, pushed and installed; user confirmed scroll-to-newest and branch icon.
- Done 12/7-12/8: reconnect/sign-in fixes, iOS connection dot, approvals + question cards, turn grouping, composer, ::preview, scheduled-runs filter, attachments + picture viewer, reply icons.
- **Uncommitted, unreviewed: Plan 2.8 offline cache** (ChatCache.kt + tests, ViewModels). Run failed (see below); brief `.briefs/p2-t8.md`, session ses_dac5f41fcffeu320FwCVhXgY1G (`ds -s` to resume). Build+test before committing.

## Next
1. Finish/review offline cache. 2. Notifications: user chose Firebase (FCM + our own relay fork); app/google-services.json saved (git-excluded); service-account key not yet created.
3. Rest of Plan 2: projects/context, rich cards, Branch. Then ROADMAP plans 3-9.

## Open
- Approval card never seen on the phone (Hermes `approvals.mode: smart` auto-approves).
- Package name `app.conduit.android` to settle with the iOS creator before any release; user may post it on Reddit.
- Chats and cron runs share one limited session.list.

## Environment
- Dashboard: `~/.local/bin/hermes-dashboard-keepalive` (running; added to Windows Startup AlwaysOn.vbs; not reboot-tested).
- Phone XQ-EC72: wireless debugging port changes; ask the user for IP:port; Windows adb with LAN IP 192.168.1.102 works best. Else `tailscale file cp ~/conduit-apk/conduit.apk xq-ec72:` (user can tap an older file by mistake).
- PC memory nearly full: builds slow, adb interop fails, ds runs time out. One Gradle at a time (`flock /tmp/conduit-gradle.lock`).
- ds can keep running server-side after its client dies: check `opencode session list` before relaunching.
- Elsewhere: hiBox wake cron now `0 6-21 * * *`. Amazon Ergo on Bedrock refuses ("Operation not allowed"); provider added to opencode.json.
