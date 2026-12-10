# 01 — Database Architecture

**Workspace:** `P:\New project 2` (`main` at `d22d397`)  
**Persistence Engine:** Room `2.6.1` + SQLite (`lifelens_mobile.db`, schema `version = 2`, `exportSchema = true`)

## Design Decisions
- **Single Source of Truth:** `IndexingRepository` (`com.vaasudhawale.lifelens.indexing`) wraps `LifeLensDatabase` and performs a one-time, non-destructive migration of any Phase 02 `sources_registry.json` entries into Room.
- **No Destructive Migrations:** `fallbackToDestructiveMigration()` is intentionally omitted; explicit `DatabaseMigrations.ALL` (`MIGRATION_1_2`) is registered.
- **App-Private Storage:** Stored under `context.getDatabasePath("lifelens_mobile.db")` with `android:allowBackup="false"`.
- **SQLite Encryption Evaluation:** Room does not encrypt SQLite by default. SQLCipher + Android Keystore key wrapping is recommended for a future security hardening pass if sensitive extracted text is cached long-term.
