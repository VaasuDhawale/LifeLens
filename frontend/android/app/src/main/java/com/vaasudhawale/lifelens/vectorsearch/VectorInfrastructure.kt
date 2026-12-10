package com.vaasudhawale.lifelens.vectorsearch

import com.vaasudhawale.lifelens.database.EmbeddingEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.ModelRegistryEntity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class ModelProfile(
    val modelId: String,
    val modelName: String,
    val modelRevision: String,
    val modality: String,
    val dimension: Int,
    val normalization: String = "l2",
    val quantizationFormat: String = "float32",
    val processingVersion: Int = 1,
)

data class VectorRecord(
    val embeddingId: String,
    val contentId: String,
    val chunkId: String?,
    val vector: FloatArray,
    val modelProfile: ModelProfile,
)

data class VectorSearchMatch(
    val embeddingId: String,
    val contentId: String,
    val chunkId: String?,
    val score: Float,
)

interface EmbeddingStore {
    fun upsertVector(record: VectorRecord)
    fun upsertBatch(records: List<VectorRecord>)
    fun listVectors(profile: ModelProfile): List<VectorRecord>
    fun removeContentVectors(contentId: String)
    fun clearModelVectors(profile: ModelProfile)
}

interface VectorIndex {
    fun validateModelProfile(profile: ModelProfile)
    fun search(queryVector: FloatArray, profile: ModelProfile, topK: Int = 10): List<VectorSearchMatch>
}

object VectorCodec {
    fun encodeFloat32(vector: FloatArray, normalize: Boolean = true): ByteArray {
        require(vector.isNotEmpty()) { "Vector must not be empty." }
        var sumSq = 0.0
        for (v in vector) {
            require(v.isFinite()) { "Vector contains non-finite value." }
            sumSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(sumSq).toFloat()
        require(!normalize || norm > 0f) { "Cannot L2-normalize a zero vector." }

        val buffer = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) {
            buffer.putFloat(if (normalize) v / norm else v)
        }
        return buffer.array()
    }

    fun decodeFloat32(bytes: ByteArray, expectedDimension: Int): FloatArray {
        require(bytes.size == expectedDimension * 4) {
            "Vector byte length ${bytes.size} does not match expected dimension $expectedDimension."
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(expectedDimension)
        for (i in 0 until expectedDimension) {
            out[i] = buffer.getFloat()
        }
        return out
    }
}

class SqliteEmbeddingStore(private val db: LifeLensDatabase) : EmbeddingStore, VectorIndex {

    override fun validateModelProfile(profile: ModelProfile) {
        require(profile.dimension > 0) { "Embedding dimension must be positive." }
        val registered = db.modelRegistryDao().getById(profile.modelId)
        if (registered != null) {
            require(
                registered.modelRevision == profile.modelRevision &&
                    registered.dimension == profile.dimension &&
                    registered.modality == profile.modality,
            ) {
                "Incompatible model profile for ${profile.modelId}: expected rev=${registered.modelRevision}, dim=${registered.dimension}, modality=${registered.modality}."
            }
        } else {
            db.modelRegistryDao().upsert(
                ModelRegistryEntity(
                    modelId = profile.modelId,
                    modelName = profile.modelName,
                    modelRevision = profile.modelRevision,
                    modality = profile.modality,
                    dimension = profile.dimension,
                    quantizationFormat = profile.quantizationFormat,
                    assetChecksum = null,
                    compatibilityStatus = "COMPATIBLE",
                    installationStatus = "SYNTHETIC_TEST_ONLY",
                ),
            )
        }
    }

    override fun upsertVector(record: VectorRecord) {
        upsertBatch(listOf(record))
    }

    override fun upsertBatch(records: List<VectorRecord>) {
        if (records.isEmpty()) return
        val firstProfile = records.first().modelProfile
        require(records.all { it.modelProfile == firstProfile }) {
            "Batch upsert cannot mix different model profiles."
        }
        validateModelProfile(firstProfile)
        val now = System.currentTimeMillis()
        val entities = records.map { rec ->
            require(rec.vector.size == firstProfile.dimension) {
                "Vector dimension ${rec.vector.size} does not match model dimension ${firstProfile.dimension}."
            }
            val blob = VectorCodec.encodeFloat32(rec.vector, normalize = firstProfile.normalization == "l2")
            EmbeddingEntity(
                embeddingId = rec.embeddingId,
                contentId = rec.contentId,
                chunkId = rec.chunkId,
                modality = firstProfile.modality,
                modelId = firstProfile.modelId,
                modelRevision = firstProfile.modelRevision,
                dimension = firstProfile.dimension,
                storageFormat = "float32_le",
                normalization = firstProfile.normalization,
                vectorBlob = blob,
                createdAt = now,
                processingStatus = "STORED",
            )
        }
        db.runInTransaction {
            db.embeddingDao().upsertAll(entities)
        }
    }

    override fun listVectors(profile: ModelProfile): List<VectorRecord> {
        validateModelProfile(profile)
        return db.embeddingDao()
            .listByModelAndModality(profile.modelId, profile.modelRevision, profile.modality)
            .map { entity ->
                VectorRecord(
                    embeddingId = entity.embeddingId,
                    contentId = entity.contentId,
                    chunkId = entity.chunkId,
                    vector = VectorCodec.decodeFloat32(entity.vectorBlob, profile.dimension),
                    modelProfile = profile,
                )
            }
    }

    override fun removeContentVectors(contentId: String) {
        db.embeddingDao().deleteByContentId(contentId)
    }

    override fun clearModelVectors(profile: ModelProfile) {
        db.embeddingDao().deleteByModel(profile.modelId, profile.modelRevision)
    }

    override fun search(queryVector: FloatArray, profile: ModelProfile, topK: Int): List<VectorSearchMatch> {
        require(topK > 0) { "topK must be positive." }
        require(queryVector.size == profile.dimension) {
            "Query vector dimension ${queryVector.size} does not match index dimension ${profile.dimension}."
        }
        val normalizedQuery = VectorCodec.decodeFloat32(
            VectorCodec.encodeFloat32(queryVector, normalize = profile.normalization == "l2"),
            profile.dimension,
        )
        val vectors = listVectors(profile)
        return vectors.map { item ->
            var dot = 0f
            for (i in normalizedQuery.indices) {
                dot += normalizedQuery[i] * item.vector[i]
            }
            VectorSearchMatch(
                embeddingId = item.embeddingId,
                contentId = item.contentId,
                chunkId = item.chunkId,
                score = dot,
            )
        }
            .sortedByDescending { it.score }
            .take(topK)
    }
}
