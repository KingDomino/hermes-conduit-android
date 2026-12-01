# Waiting on the user

- [ ] **Phone test, off-cable:** install Tailscale on the Xperia (same account), scan the `tools/conduit-pair` QR, sign in to https://sufeipo.tail9cc8f.ts.net:9443 (user `nick`, password in `~/.hermes/conduit-login.txt`).
- [ ] **Re-run the link-cut test** on the new build (Reconnecting banner, no jump to top, Stop stays while Hermes writes).
- [ ] **Push transport decision** (ROADMAP "Open decision") — blocks Plan 3 (notifications) and Plan 5 (calls).

# Notes
- Hermes web UI on the PC now needs the same login (public_url set). Undo: restore `~/.hermes/config.yaml.bak-conduit-*`, `tailscale serve --https=9443 off`.
