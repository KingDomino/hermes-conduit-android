# Conduit for Android: Privacy Policy

*DRAFT, last updated: 2026-12-10. Fill in the contact email and review before publishing. This is not legal advice.*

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

- **Location (only if you turn it on in Settings > Location).** While you talk to Hermes, or when you open the app, Conduit can send your phone's position, at the detail you choose (saved places only, your area, or precise), to the Hermes profile you picked. It is encrypted on your phone before it is sent and goes only to your Hermes server (never to the developer or the notification relay). If you also turn on background sharing at Precise, or Walking past in Pulse, the app asks Android for background location so it can notice when you walk past a kind of shop Pulse asked it to watch while the app is closed; those entries are reported to your Hermes server the same way. You can pause it, choose how long the server keeps it, and delete it from the server in the same screen. Saved places' coordinates stay on your phone.
- **Health data (only if you turn it on in Settings > Health).** Conduit reads the groups you choose (such as steps, heart rate, sleep, workouts, weight — including older history when you choose a history window in that screen) from Health Connect, with your permission in Health Connect, and sends them, encrypted on your phone, to your Hermes server only. It is never sent to the developer, never used for advertising and never sold. Turn it off in the same screen, optionally deleting what the server holds.

## Stored on your device

Your sign-in credentials (in Android Keystore-protected storage), saved chat
lists and copies of recent conversations, your settings, and pictures you chose
for bots. This is kept so the app opens quickly and is excluded from cloud
backup. You can erase saved chats under **Settings > Help & privacy > Delete
Saved Chats**, sign out of a dashboard to remove its credentials, or uninstall
the app to remove everything.

## Notifications

If you turn on notifications, the app registers an anonymous Firebase Cloud Messaging token with the notification relay you pair it with — a relay you run yourself; the developer operates none and receives nothing. Notification contents are encrypted on your Hermes server so that the relay and Google cannot read them; the relay and Google see that a notification was sent and its timing. Turn notifications off in Settings > Notifications to delete the registration.

## Permissions

- **Internet / network state:** to reach your server.
- **Microphone:** only when you use dictation or voice conversation.
- **Notifications:** to show alerts if you enable them.
- **Location (approximate and precise):** only after you turn on Settings > Location. The background-location permission is asked for only when background sharing at Precise (or Pulse Walking past) is on, so geofences can report shops you walk past; nothing is tracked while those are off.
- **Health Connect (read only, per group):** only after you turn on Settings > Health and allow each in Health Connect.
- **Camera:** the app opens your phone's camera app to take a picture; it does not access the camera itself. The sign-in screen's QR scanner uses the camera on-device to read a pairing code you point it at; images never leave the phone.

## Children

The app is not directed to children under 13 and does not knowingly collect data from them.

## Changes and contact

Changes are published in this file in the project repository, with the date above.
Questions: [YOUR CONTACT EMAIL] or https://github.com/twbluenaxela/conduit-android/issues
