package com.vaasudhawale.lifelens.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE sources ADD COLUMN last_reconciled_at INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_files_indexing_status ON files(indexing_status)",
            )
        }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS lexical_postings (" +
                    "term TEXT NOT NULL, " +
                    "file_id TEXT NOT NULL, " +
                    "filename_tf INTEGER NOT NULL, " +
                    "content_tf INTEGER NOT NULL, " +
                    "total_tf INTEGER NOT NULL, " +
                    "PRIMARY KEY(term, file_id), " +
                    "FOREIGN KEY(file_id) REFERENCES files(file_id) ON DELETE CASCADE" +
                    ")",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lexical_postings_term ON lexical_postings(term)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lexical_postings_file_id ON lexical_postings(file_id)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS lexical_doc_stats (" +
                    "file_id TEXT NOT NULL PRIMARY KEY, " +
                    "filename_length INTEGER NOT NULL, " +
                    "content_length INTEGER NOT NULL, " +
                    "total_length INTEGER NOT NULL, " +
                    "updated_at INTEGER NOT NULL, " +
                    "FOREIGN KEY(file_id) REFERENCES files(file_id) ON DELETE CASCADE" +
                    ")",
            )
        }
    }

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS offline_cached_files (" +
                    "cache_id TEXT NOT NULL PRIMARY KEY, " +
                    "laptop_id TEXT NOT NULL, " +
                    "laptop_device_id TEXT NOT NULL, " +
                    "laptop_name TEXT NOT NULL, " +
                    "remote_file_id TEXT NOT NULL, " +
                    "remote_source_id TEXT, " +
                    "file_name TEXT NOT NULL, " +
                    "file_type TEXT NOT NULL, " +
                    "mime_type TEXT NOT NULL, " +
                    "content_hash TEXT NOT NULL, " +
                    "file_size INTEGER NOT NULL, " +
                    "remote_modified_at INTEGER NOT NULL, " +
                    "downloaded_at INTEGER NOT NULL, " +
                    "last_synced_at INTEGER NOT NULL, " +
                    "local_source_id TEXT NOT NULL, " +
                    "local_file_id TEXT NOT NULL, " +
                    "local_content_id TEXT, " +
                    "storage_path TEXT NOT NULL, " +
                    "cache_state TEXT NOT NULL, " +
                    "authorization_state TEXT NOT NULL, " +
                    "error_message TEXT" +
                    ")",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_cached_files_laptop_id ON offline_cached_files(laptop_id)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_offline_cached_files_laptop_device_id_remote_file_id ON offline_cached_files(laptop_device_id, remote_file_id)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_cached_files_local_file_id ON offline_cached_files(local_file_id)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_offline_cached_files_content_hash ON offline_cached_files(content_hash)")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
