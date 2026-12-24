# Backend lifecycle management

## Architecture
The Windows native shell (`desktop/LifeLens.cs`) manages the packaged FastAPI/Uvicorn Python sidecar (`desktop/server.py`) automatically with **zero visible terminal windows** and **no dependency on the Vite development server**.

## Startup sequence
1. Acquire exclusive single-instance profile lock (`%LOCALAPPDATA%\LifeLens\session.lock`, `FileShare.None`).
2. Generate a 256-bit CSPRNG session token in memory.
3. Launch `runtime\python.exe -IB -m desktop.server` with `CreateNoWindow=true`, `UseShellExecute=false`, redirected `stdin`/`stdout`/`stderr`, `HF_HUB_OFFLINE=1`, `HF_HUB_DISABLE_TELEMETRY=1`, and `OMP_NUM_THREADS=2`.
4. Send the session token over the inherited anonymous `stdin` pipe.
5. Sidecar binds `127.0.0.1:0` with `SO_EXCLUSIVEADDRUSE` (never touches port `8000` or any foreign service) and writes the chosen ephemeral port to `stdout`.
6. Shell polls `GET /api/v1/health` with `X-LifeLens: <token>` and verifies `app_name == "LifeLens AI"`, `basic == true`, and `version == "0.1.1"`.
7. Shell initializes private-mode WebView2, injects `X-LifeLens` on same-origin requests, and navigates to `http://127.0.0.1:<port>/`.
8. FastAPI lifespan starts the single background indexing worker asynchronously.

## Supervision, crash recovery, and orphan prevention
- **Windows stdin deadlock fix**: On Windows, `supervise()` uses non-blocking `PeekNamedPipe` polling every `200 ms` instead of a blocking `sys.stdin.readline()`. A pending synchronous pipe read previously deadlocked Fortran/OpenBLAS DLL initialization (`scipy.special._ufuncs` / `scipy.interpolate._fitpack`) during first `sentence_transformers` import, causing the first AI indexing run to hang indefinitely at 0% CPU.
- **Graceful shutdown**: Closing the shell closes `stdin`; `PeekNamedPipe` wakes `server.should_exit = True`, joins the indexing worker (3 s timeout), closes SQLite, and exits cleanly (`0`).
- **Orphan prevention**: If the shell crashes or is force-killed, Windows closes the write handle of the anonymous pipe; `PeekNamedPipe` returns `FALSE` (`ERROR_BROKEN_PIPE`) and the sidecar exits automatically.
- **Crash restart with backoff**: A `1500 ms` shell timer monitors `child.HasExited` and restarts with exponential backoff (`1s, 2s, 4s, 8s`). Fixed `healthyAt` tracking so `attempts` resets after `60 s` of healthy uptime, allowing recovery from isolated transient crashes while stopping rapid crash loops after 4 attempts.
- **Optional tray & launch at sign-in**: Neither is active by default. Users explicitly trigger tray minimization or toggle `HKCU\Software\Microsoft\Windows\CurrentVersion\Run\LifeLens` in Settings.

## Verified results (2026-12-23)
| Check | Result |
|---|---|
| Port `8000` occupied by dummy listener | PASS — sidecar bound `61927`; port `8000` untouched |
| Graceful shutdown (`stdin` closed) | PASS — exit `0` in `311 ms` |
| Abrupt parent kill (orphan prevention) | PASS — sidecar auto-exited in `802 ms` |
| Launch at sign-in default | PASS — `HKCU\...\Run\LifeLens` unset by default |
| Interactive tray minimize/restore & double-instance `MessageBox` & live crash-restart UI reconnect | Code inspected; interactive GUI test **NOT TESTED** |
