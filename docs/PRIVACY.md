# Conduit for Android: Privacy Policy

*DRAFT, last updated: 2026-12-09. Fill in the bracketed items and review before publishing. This is not legal advice.*

Conduit for Android ("the app") is an independent, open-source client for a
Hermes server that **you** run or have access to. It is not affiliated with or
endorsed by Nous Research. It is based on Hermes Conduit for iOS by kaishi00 (MIT License).

## What the developer collects

Nothing. The developer runs no server that receives your conversations,
account details or usage data, and the app contains no advertising or analytics
or crash-reporting service.

## Where your data goes

- **Your Hermes server.** You enter the address of your dashboard (for example a
  home or Tailscale address) and sign in. Your messages, attachments, voice
  recordings you choose to send, and your replies travel between the app and
  that server, which is controlled by you or whoever runs it. How that server
  handles data is outside this app's control. Addresses starting with `https://`
  are encrypted in transit; the app also allows `http://` for private networks
  and warns you when an `http://` address is not on a private network.
- **Models and providers.** Anything you send is passed on by your Hermes server to the model providers it is configured to use, under their policies.
- **Speech.** Dictation uses your phone's own speech recognition service (which
  may be provided by Google or another vendor under their policy) or, if you pick it, your Hermes server. Read Aloud uses your phone's text-to-speech or your Hermes server.

## Stored on your device

Your sign-in credentials (in Android Keystore-protected storage), saved chat
lists and copies of recent conversations, your settings, and pictures you chose
for bots. This is kept so the app opens quickly and is excluded from cloud
backup. You can erase saved chats under **Settings > Help & privacy > Delete
Saved Chats**, sign out of a dashboard to remove its credentials, or uninstall
the app to remove everything.

## Notifications

[CHOOSE ONE and delete the other]

- **Option 1 (no push in this version):** The app shows notifications only while it is connected to your server. No notification service is used.
- **Option 2 (shared relay run by the developer):** If you turn on notifications, the app registers an anonymous Firebase Cloud Messaging token with a notification relay operated by [NAME]. Notification contents are encrypted on your server so that the relay and Google cannot read them; the relay and Google see that a notification was sent and its timing. Turn notifications off in Settings > Notifications to delete the registration.

## Permissions

- **Internet / network state:** to reach your server.
- **Microphone:** only when you use dictation or voice conversation.
- **Notifications:** to show alerts if you enable them.
- **Camera:** the app opens your phone's camera app to take a picture; it does not access the camera itself.

## Children

The app is not directed to children under 13 and does not knowingly collect data from them.

## Changes and contact

Changes are published in this file in the project repository, with the date above.
Questions: [YOUR CONTACT EMAIL] or https://github.com/twbluenaxela/conduit-android/issues
