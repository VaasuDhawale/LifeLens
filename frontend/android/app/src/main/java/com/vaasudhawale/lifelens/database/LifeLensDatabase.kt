package com.vaasudhawale.lifelens.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SourceEntity::class,
        ContentEntity::class,
        FileEntity::class,
        DocumentChunkEntity::class,
        EmbeddingEntity::class,
        ModelRegistryEntity::class,
        IndexingJobEntity::class,
        IndexingErrorEntity::class,
        LexicalPostingEntity::class,
        LexicalDocStatEntity::class,
        OfflineCachedFileEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class LifeLensDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun contentDao(): ContentDao
    abstract fun fileDao(): FileDao
    abstract fun chunkDao(): ChunkDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun modelRegistryDao(): ModelRegistryDao
    abstract fun indexingJobDao(): IndexingJobDao
    abstract fun indexingErrorDao(): IndexingErrorDao
    abstract fun lexicalDao(): LexicalDao
    abstract fun offlineCacheDao(): OfflineCacheDao

    companion object {
        const val DATABASE_NAME = "lifelens_mobile.db"

        @Volatile
        private var instance: LifeLensDatabase? = null

        fun getInstance(context: Context): LifeLensDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LifeLensDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(*DatabaseMigrations.ALL)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
