package com.vaasudhawale.lifelens.search

import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LexicalDocStatEntity
import com.vaasudhawale.lifelens.database.LexicalPostingEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase

class SearchIndexRepository(private val db: LifeLensDatabase) {

    fun indexFile(file: FileEntity) {
        val filenameTokens = MultilingualTokenizer.termFrequencies("${file.displayName} ${file.extension}")
        val chunks = file.contentId?.let { db.chunkDao().listByContentId(it) }.orEmpty()
        val contentText = chunks.joinToString("\n") { it.unicodeText }
        val contentTokens = MultilingualTokenizer.termFrequencies(contentText)

        val allTerms = (filenameTokens.keys + contentTokens.keys).distinct()
        val postings = allTerms.map { term ->
            val fnTf = filenameTokens[term] ?: 0
            val ctTf = contentTokens[term] ?: 0
            LexicalPostingEntity(
                term = term,
                fileId = file.fileId,
                filenameTf = fnTf,
                contentTf = ctTf,
                totalTf = fnTf + ctTf,
            )
        }
        val fnLen = filenameTokens.values.sum()
        val ctLen = contentTokens.values.sum()
        val stat = LexicalDocStatEntity(
            fileId = file.fileId,
            filenameLength = fnLen,
            contentLength = ctLen,
            totalLength = (fnLen + ctLen).coerceAtLeast(1),
            updatedAt = System.currentTimeMillis(),
        )

        db.runInTransaction {
            db.lexicalDao().deletePostingsForFile(file.fileId)
            if (postings.isNotEmpty()) {
                postings.chunked(250).forEach { batch ->
                    db.lexicalDao().upsertPostings(batch)
                }
            }
            db.lexicalDao().upsertDocStat(stat)
        }
    }

    fun removeFile(fileId: String) {
        db.runInTransaction {
            db.lexicalDao().deletePostingsForFile(fileId)
            db.lexicalDao().deleteDocStatForFile(fileId)
        }
    }

    fun reconcileMissingFiles(): Int {
        val indexedIds = db.lexicalDao().listAllDocStats().map { it.fileId }.toHashSet()
        var added = 0
        var offset = 0
        while (true) {
            val batch = db.fileDao().listAll(200, offset)
            if (batch.isEmpty()) break
            for (file in batch) {
                if (file.fileId !in indexedIds && file.accessStatus == "accessible") {
                    indexFile(file)
                    added++
                }
            }
            offset += batch.size
        }
        return added
    }
}
