# 06 — Windows & Mobile Connection Guide

- **Backend Entry Point:** `app.main:app` launched via `backend/start.ps1` (`127.0.0.1:8000`).
- **Private HTTPS Transport:** Terminate TLS via Tailscale Serve (never Tailscale Funnel or public port forwarding).
- **Pairing & Revocation:** Short-lived challenge + 6-digit code -> pending Windows approval -> Keystore-backed token on Android -> instant revocation from Desktop Settings.
