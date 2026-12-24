# Release preparation

## Release directory (`release/windows/`)
- `LifeLens-Setup.exe` — `308,068,466` bytes (`293.8 MiB`)
- `SHA256SUMS.txt` — `AE6D5A9CAC403AF348D7B83BC15D6AAA1CE5DC7300E61EB03970E3736007041D  LifeLens-Setup.exe`
- `INSTALLATION-GUIDE.md` — user-facing install, setup, data-location, upgrade, and uninstall instructions
- `RELEASE-NOTES.md` — v0.1.1 summary and known limitations

## Release gate checklist
- [x] Approved Dashboard V22 preserved; Windows onboarding/settings isolated to `--mode windows`
- [x] Zero personal files, databases, embeddings, `.venv`, `node_modules`, `.git`, keys, or `test_data/` in installer (`bundle.py` allowlist/denylist + strict `12,054`-file SHA-256 verification)
- [x] Packaged frontend connects to packaged sidecar without Vite dev server
- [x] Localhost-only authenticated API (`127.0.0.1:0`, per-session token over stdin pipe)
- [x] Automated suites green (pytest `50/50`, typecheck, dashboard `6/6`, Android `34/34` prior to desktop-only edits)
- [x] Isolated install, 6-screen onboarding + Settings revisit, search/OCR/semantic/hybrid/visual, restart, clean isolation, reinstall, and uninstall verified
- [ ] Clean-machine Windows VM/account test (NOT TESTED — no VM/Sandbox available)
- [ ] Windows Authenticode code signing (NOT SIGNED — no signing certificate available)
- [ ] Git history cleanup for previously committed `test_data/` files (awaiting owner approval)
- [ ] Git commit, push, and GitHub Release publication (stopped as requested; awaiting owner approval)
