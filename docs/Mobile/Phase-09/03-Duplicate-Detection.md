# 03 — Cross-Device Duplicate Detection

- **Service:** `SearchResultDeduplicator` (`frontend/android/app/src/main/java/com/vaasudhawale/lifelens/federated/SearchResultDeduplicator.kt`)
- **Identity & Grouping Rules:**
  - Every result carries a composite identity `${sourceDeviceId}:${opaqueFileId}` to prevent cross-device ID collisions.
  - Duplicate grouping uses **verified SHA-256 content hashes only** (`contentHash.length >= 32`), never filenames alone.
  - Identical content across Phone, Laptop, and Offline Cache receives a shared `duplicateGroupId` (`sha256:<prefix>`) and a `duplicateCopies` list so users see all available copies without deleting originals or allowing one device to authorize another.
  - Identical filenames with different SHA-256 hashes remain separate, ungrouped results.
