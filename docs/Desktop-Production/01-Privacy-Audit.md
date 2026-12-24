# Exposure audit

Before changes, main and the local origin/main reference contained 22 original files (23,520,897 bytes), including 12 PDFs, four Word documents, a spreadsheet and two PNGs. The reported PDF entered history at 9843a01. A checkout could supply real files independently of any API. The CLI defaulted to this directory and the API permitted it implicitly. No evidence establishes which actions occurred on the receiving computer.

| Possible exposure | Evidence |
|---|---|
| Original files | Confirmed in Git. All 22 copied privately and SHA-256 checked before untracking. |
| Uploaded copies | No tracked storage/uploads found. Neither DAX match was an upload. |
| Previews | No tracked preview cache identified. Three tracked UI screenshots and a historical walkthrough warrant review. |
| Extracted text, stale paths and vectors | Present in ignored developer snapshots. One DAX record references a missing download and one a present fixture. No tracked FAISS, NPZ or SQLite files found in the local history path scan. |
| Demonstration data | The old sample directory contained real files. Source and report review found references to filenames and developer paths. |
| Remote access | Disabled by default. No evidence it caused this incident. The other laptop and its configuration were unavailable. |

Local APK inspection covered the LFS APK, beta, unsigned and V22 test builds. Archive paths and JS, JSON and DEX marker checks found no fixture names or corresponding document payloads. The unsigned metadata match was Kotlin tooling. The two local mobile model ZIP listings also passed. Public GitHub release API returned zero releases at check time. Private drafts, other clones and deleted assets remain unknown. The history scan covered reachable path names, not all historical blob contents. A targeted current-source secret pattern scan cannot exclude all credentials.

## Manual remediation before distribution

1. Restrict access to affected copies, review screenshots, old videos, Git LFS objects, logs, forks and release attachments privately. Notify recipients and coordinate removal of downloaded copies. Keep original documents outside distribution.
2. Inspect full history with a local secret scanner. Revoke and rotate any exposed tokens, signing or pairing credentials at their issuers. Invalidate affected device sessions. Do not paste values into reports.
3. Review staged removals and ignore rules. After explicit authorization, coordinate a separate backed-up history cleanup across branches and tags, provider cache and LFS cleanup, and fresh clones with all collaborators. A normal commit alone leaves historical files retrievable.
4. Recheck a fresh clone and every release payload before publishing. No history rewrite, release deletion, push or publication was performed.

