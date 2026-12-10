# 05 & 06 — Installation, Windows Startup & Connection Guide

See [release/android/INSTALLATION-GUIDE.md](../../../release/android/INSTALLATION-GUIDE.md) and [backend/start.ps1](../../../backend/start.ps1).
- Start Windows backend from `P:\New project 2`: `.\backend\start.ps1` (binds `127.0.0.1:8000` using `.venv\Scripts\python.exe -m uvicorn app.main:app`).
- To use Mobile Access: configure private HTTPS (e.g., Tailscale Serve), enable `ENABLE_REMOTE_ACCESS=true`, share folders in Desktop Settings, pair Android via Challenge ID + 6-digit code, and approve on Windows. Never disable Windows Firewall or TLS validation.
