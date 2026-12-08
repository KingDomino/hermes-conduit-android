# Conduit push relay (Android / FCM fork)

A fork of the [kaishi00/hermes-conduit-notifier](https://github.com/kaishi00/hermes-conduit-notifier)
push relay, version 0.29.0, that delivers to the Android Conduit app through
Firebase Cloud Messaging (HTTP v1) instead of APNs.

The HTTP API, installation registration, pairing and event flow are the
upstream relay's. What changes is the transport: with `FCM_SERVICE_ACCOUNT_PATH`
set, pushes go out as data-only FCM messages (`message.data.payload` carries
the same payload an iOS push would), the app decrypts and draws them, and the
Apple credentials are not needed.

MIT licensed; see [LICENSE](./LICENSE).

## Requirements

- Node.js 22 or newer.
- A Firebase project with the `app.conduit.android` Android app, and a service
  account JSON with the Firebase Cloud Messaging API enabled.

## Environment

| Variable | Meaning |
| --- | --- |
| `PUBLIC_URL` | Public HTTPS URL of the relay. Must be `https://`; the relay refuses to start otherwise. |
| `DATA_PATH` | Where the relay persists installations, pairings and pending decisions, e.g. `./relay-data.json`. |
| `APNS_TOPIC` | The app id, kept from upstream. On this fork it is the Android package name: `app.conduit.android`. Registration requests must carry the same `bundle_id`. |
| `FCM_SERVICE_ACCOUNT_PATH` | Path to the Firebase service account JSON. Setting it selects FCM delivery and makes the APNs variables unnecessary. |
| `RELAY_TOKEN_PROOF` | `required` (default) or `optional`. Registration proof is a nonce pushed to the device; use `optional` for app builds that do not support it yet. |
| `HOST` / `PORT` | Listen address and port (default `127.0.0.1:9120`). |

Optional: `TRUST_PROXY`, the `RELAY_*` capacity limits, `CRASH_REPORTS_TOKEN`
and the rest of the upstream relay's settings still apply.

## Running on a PC

1. Install Node 22+ and put the service account JSON somewhere private, e.g.
   `./service-account.json` (gitignored).
2. Expose the relay over HTTPS. A Tailscale funnel/serve is the easy way:

   ```sh
   tailscale serve --bg 9120
   ```

   Use the resulting `https://…ts.net` URL as `PUBLIC_URL`.
3. Start it:

   ```sh
   RELAY_TOKEN_PROOF=optional \
   PUBLIC_URL=https://your-machine.tailnet.ts.net \
   DATA_PATH=./relay-data.json \
   APNS_TOPIC=app.conduit.android \
   FCM_SERVICE_ACCOUNT_PATH=./service-account.json \
   node src/server.mjs
   ```

4. Check `GET /healthz`, then point the app and Hermes gateway at the same
   `PUBLIC_URL`.

Run the tests with `node --test` (Node 22+). No network or real Firebase
credentials are needed for the tests.
