# 02 — Bug Detection and Repairs

## Confirmed Fixes Applied in This Phase

1. **HTTP Framing / Chunked Body Bypass Guard (`app/http_policy.py`)**
   - **Issue:** `LocalHTTPPolicy._rejection` enforced `Content-Length` bounds on `POST`/`PUT`/`PATCH`, but did not reject `Transfer-Encoding` headers, which could allow chunked framing mismatches.
   - **Fix:** Explicitly reject any `POST`/`PUT`/`PATCH` request carrying a `Transfer-Encoding` header with `411`.
   - **Verification:** Covered by `test_remote_access_disabled_by_default_and_security_headers` in `tests/test_cross_device_security.py`.

2. **Clickjacking Protection Header (`app/http_policy.py`)**
   - **Issue:** Responses lacked `X-Frame-Options` protection.
   - **Fix:** Added `X-Frame-Options: SAMEORIGIN` to `send_with_headers` so same-origin `PreviewPanel` frames continue working while third-party framing is blocked.

3. **Explicitly Gated Cross-Device Route Isolation (`app/http_policy.py`, `app/config.py`, `routes/remote.py`)**
   - **Issue:** No safe integration path existed for future mobile clients to query the laptop without weakening localhost-only desktop endpoints.
   - **Fix:** Added `enable_remote_access: bool = False` in `Settings` and scoped private-network access strictly to `/api/v1/remote/*` when explicitly enabled, keeping all desktop routes (`/api/v1/files`, `/api/v1/index`, `/api/v1/search`, `/api/v1/clusters`) strictly loopback-only.

4. **Frontend Shared Search Provider Contracts (`frontend/src/services/searchProviders.ts`)**
   - **Issue:** No provider abstraction separated desktop-local, android-local, and laptop-remote search contracts.
   - **Fix:** Implemented `DesktopLocalSearchProvider`, `AndroidLocalSearchProvider`, and `LaptopRemoteSearchProvider` with normalized `SharedSearchQuery`, `SharedSearchResult`, `SharedMatchEvidence`, `SharedPreviewReference`, `SharedRankingInfo`, and `ProviderCapabilityStatus` types.
