package com.vaasudhawale.lifelens.embeddings

import android.content.Context
import android.net.Uri
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.ModelRegistryEntity
import com.vaasudhawale.lifelens.vectorsearch.ModelProfile
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipInputStream

object OnnxSessionLifecycleLock {
    val lock: ReentrantLock = ReentrantLock()
}

data class ModelManifest(
    val modelId: String,
    val modelName: String,
    val modelRevision: String,
    val modality: String,
    val dimension: Int,
    val maxSeqLength: Int,
    val queryPrefix: String,
    val passagePrefix: String,
    val pooling: String,
    val normalization: String,
    val license: String,
    val quantizationFormat: String,
    val onnxFile: String,
    val onnxSha256: String,
    val onnxSizeBytes: Long,
    val tokenizerFile: String,
    val tokenizerSha256: String,
) {
    fun toProfile(): ModelProfile = ModelProfile(
        modelId = modelId,
        modelName = modelName,
        modelRevision = modelRevision,
        modality = modality,
        dimension = dimension,
        normalization = normalization,
        quantizationFormat = quantizationFormat,
        processingVersion = 1,
    )

    companion object {
        fun fromJson(json: JSONObject): ModelManifest? {
            val modelId = json.optString("modelId")
            val onnxFile = json.optString("onnxFile")
            val onnxSha = json.optString("onnxSha256")
            val tokFile = json.optString("tokenizerFile")
            val tokSha = json.optString("tokenizerSha256")
            if (modelId.isBlank() || onnxFile.isBlank() || onnxSha.isBlank() || tokFile.isBlank() || tokSha.isBlank()) {
                return null
            }
            return ModelManifest(
                modelId = modelId,
                modelName = json.optString("modelName", modelId),
                modelRevision = json.optString("modelRevision", "v1"),
                modality = json.optString("modality", "text"),
                dimension = json.optInt("dimension", 384),
                maxSeqLength = json.optInt("maxSeqLength", 512),
                queryPrefix = json.optString("queryPrefix", "query: "),
                passagePrefix = json.optString("passagePrefix", "passage: "),
                pooling = json.optString("pooling", "mean"),
                normalization = json.optString("normalization", "l2"),
                license = json.optString("license", "MIT"),
                quantizationFormat = json.optString("quantizationFormat", "QUInt8"),
                onnxFile = onnxFile,
                onnxSha256 = onnxSha,
                onnxSizeBytes = json.optLong("onnxSizeBytes", 0L),
                tokenizerFile = tokFile,
                tokenizerSha256 = tokSha,
            )
        }
    }
}

data class InstalledModelState(
    val installed: Boolean,
    val compatible: Boolean,
    val manifest: ModelManifest?,
    val modelDir: File?,
    val storageBytes: Long,
    val status: String,
    val error: String? = null,
)

data class VisualModelManifest(
    val modelId: String,
    val modelName: String,
    val modelRevision: String,
    val modality: String,
    val dimension: Int,
    val maxSeqLength: Int,
    val imageSize: Int,
    val normalization: String,
    val license: String,
    val quantizationFormat: String,
    val visionOnnxFile: String,
    val visionOnnxSha256: String,
    val visionOnnxSizeBytes: Long,
    val textOnnxFile: String,
    val textOnnxSha256: String,
    val textOnnxSizeBytes: Long,
    val tokenizerFile: String,
    val tokenizerSha256: String,
    val preprocessorFile: String,
    val preprocessorSha256: String,
) {
    fun toProfile(): ModelProfile = ModelProfile(
        modelId = modelId,
        modelName = modelName,
        modelRevision = modelRevision,
        modality = modality,
        dimension = dimension,
        normalization = normalization,
        quantizationFormat = quantizationFormat,
        processingVersion = 1,
    )

    companion object {
        fun fromJson(json: JSONObject): VisualModelManifest? {
            val modelId = json.optString("modelId")
            val visionOnnx = json.optString("visionOnnxFile")
            val visionSha = json.optString("visionOnnxSha256")
            val textOnnx = json.optString("textOnnxFile")
            val textSha = json.optString("textOnnxSha256")
            val tokFile = json.optString("tokenizerFile")
            val tokSha = json.optString("tokenizerSha256")
            val preFile = json.optString("preprocessorFile")
            val preSha = json.optString("preprocessorSha256")
            if (modelId.isBlank() || visionOnnx.isBlank() || visionSha.isBlank() ||
                textOnnx.isBlank() || textSha.isBlank() || tokFile.isBlank() || tokSha.isBlank() ||
                preFile.isBlank() || preSha.isBlank()
            ) {
                return null
            }
            return VisualModelManifest(
                modelId = modelId,
                modelName = json.optString("modelName", modelId),
                modelRevision = json.optString("modelRevision", "v1"),
                modality = json.optString("modality", "visual"),
                dimension = json.optInt("dimension", 512),
                maxSeqLength = json.optInt("maxSeqLength", 77),
                imageSize = json.optInt("imageSize", 224),
                normalization = json.optString("normalization", "l2"),
                license = json.optString("license", "MIT"),
                quantizationFormat = json.optString("quantizationFormat", "FP16"),
                visionOnnxFile = visionOnnx,
                visionOnnxSha256 = visionSha,
                visionOnnxSizeBytes = json.optLong("visionOnnxSizeBytes", 0L),
                textOnnxFile = textOnnx,
                textOnnxSha256 = textSha,
                textOnnxSizeBytes = json.optLong("textOnnxSizeBytes", 0L),
                tokenizerFile = tokFile,
                tokenizerSha256 = tokSha,
                preprocessorFile = preFile,
                preprocessorSha256 = preSha,
            )
        }
    }
}

data class InstalledVisualModelState(
    val installed: Boolean,
    val compatible: Boolean,
    val manifest: VisualModelManifest?,
    val modelDir: File?,
    val storageBytes: Long,
    val status: String,
    val error: String? = null,
)

object ModelManager {
    const val DEFAULT_MODEL_ID = "intfloat/multilingual-e5-small"
    const val DEFAULT_VISUAL_MODEL_ID = "laion/CLIP-ViT-B-32-laion2B-s34B-b79K"
    private const val MODELS_ROOT = "lifelens_models"
    private const val MAX_PACKAGE_BYTES = 550L * 1024L * 1024L

    fun modelsRoot(context: Context): File {
        val dir = File(context.filesDir, MODELS_ROOT)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun safeDirName(modelId: String): String =
        modelId.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    fun getInstalledState(context: Context, modelId: String = DEFAULT_MODEL_ID): InstalledModelState {
        val modelDir = File(modelsRoot(context), safeDirName(modelId))
        val manifestFile = File(modelDir, "model_manifest.json")
        if (!manifestFile.exists()) {
            return InstalledModelState(
                installed = false,
                compatible = false,
                manifest = null,
                modelDir = null,
                storageBytes = 0L,
                status = "NOT_INSTALLED",
            )
        }
        val manifest = runCatching {
            ModelManifest.fromJson(JSONObject(manifestFile.readText(Charsets.UTF_8)))
        }.getOrNull() ?: return InstalledModelState(
            installed = false,
            compatible = false,
            manifest = null,
            modelDir = modelDir,
            storageBytes = dirSize(modelDir),
            status = "CORRUPTED_MANIFEST",
            error = "Model manifest is invalid.",
        )

        val onnx = File(modelDir, manifest.onnxFile)
        val tok = File(modelDir, manifest.tokenizerFile)
        if (!onnx.exists() || !tok.exists()) {
            return InstalledModelState(
                installed = false,
                compatible = false,
                manifest = manifest,
                modelDir = modelDir,
                storageBytes = dirSize(modelDir),
                status = "INCOMPLETE",
                error = "Model weights or tokenizer missing.",
            )
        }
        val onnxOk = sha256File(onnx).equals(manifest.onnxSha256, ignoreCase = true)
        val tokOk = sha256File(tok).equals(manifest.tokenizerSha256, ignoreCase = true)
        if (!onnxOk || !tokOk) {
            return InstalledModelState(
                installed = false,
                compatible = false,
                manifest = manifest,
                modelDir = modelDir,
                storageBytes = dirSize(modelDir),
                status = "CHECKSUM_MISMATCH",
                error = "Model asset integrity check failed.",
            )
        }
        return InstalledModelState(
            installed = true,
            compatible = manifest.dimension > 0 && manifest.modality == "text",
            manifest = manifest,
            modelDir = modelDir,
            storageBytes = dirSize(modelDir),
            status = "INSTALLED",
        )
    }

    fun installFromLocalDirectory(
        context: Context,
        sourceDir: File,
        db: LifeLensDatabase? = null,
    ): InstalledModelState {
        val manifestFile = File(sourceDir, "model_manifest.json")
        if (!manifestFile.exists()) {
            return InstalledModelState(false, false, null, null, 0L, "INVALID_PACKAGE", "Missing model_manifest.json")
        }
        val manifest = runCatching {
            ModelManifest.fromJson(JSONObject(manifestFile.readText(Charsets.UTF_8)))
        }.getOrNull() ?: return InstalledModelState(false, false, null, null, 0L, "INVALID_PACKAGE", "Invalid model_manifest.json")

        val srcOnnx = File(sourceDir, manifest.onnxFile)
        val srcTok = File(sourceDir, manifest.tokenizerFile)
        if (!srcOnnx.exists() || !srcTok.exists()) {
            return InstalledModelState(false, false, manifest, null, 0L, "INVALID_PACKAGE", "Missing model or tokenizer file.")
        }
        if (!sha256File(srcOnnx).equals(manifest.onnxSha256, ignoreCase = true) ||
            !sha256File(srcTok).equals(manifest.tokenizerSha256, ignoreCase = true)
        ) {
            return InstalledModelState(false, false, manifest, null, 0L, "CHECKSUM_MISMATCH", "Package checksum verification failed.")
        }

        val targetDir = File(modelsRoot(context), safeDirName(manifest.modelId))
        val tmpDir = File(modelsRoot(context), "${safeDirName(manifest.modelId)}.tmp")
        tmpDir.deleteRecursively()
        tmpDir.mkdirs()
        try {
            manifestFile.copyTo(File(tmpDir, "model_manifest.json"), overwrite = true)
            srcOnnx.copyTo(File(tmpDir, manifest.onnxFile), overwrite = true)
            srcTok.copyTo(File(tmpDir, manifest.tokenizerFile), overwrite = true)
            targetDir.deleteRecursively()
            if (!tmpDir.renameTo(targetDir)) {
                tmpDir.copyRecursively(targetDir, overwrite = true)
                tmpDir.deleteRecursively()
            }
        } catch (exc: Exception) {
            tmpDir.deleteRecursively()
            return InstalledModelState(false, false, manifest, null, 0L, "INSTALL_ERROR", exc.message)
        }

        db?.modelRegistryDao()?.upsert(
            ModelRegistryEntity(
                modelId = manifest.modelId,
                modelName = manifest.modelName,
                modelRevision = manifest.modelRevision,
                modality = manifest.modality,
                dimension = manifest.dimension,
                quantizationFormat = manifest.quantizationFormat,
                assetChecksum = manifest.onnxSha256,
                compatibilityStatus = "COMPATIBLE",
                installationStatus = "INSTALLED",
            ),
        )
        return getInstalledState(context, manifest.modelId)
    }

    fun importModelZipFromUri(
        context: Context,
        uri: Uri,
        db: LifeLensDatabase? = null,
    ): InstalledModelState {
        val staging = File(context.cacheDir, "model_import_${System.currentTimeMillis()}")
        staging.mkdirs()
        return try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return InstalledModelState(false, false, null, null, 0L, "OPEN_FAILED", "Cannot open model package.")
            var totalBytes = 0L
            val canonicalRoot = staging.canonicalPath + File.separator
            ZipInputStream(stream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val fileName = File(entry.name).name
                    if (fileName !in setOf("model_manifest.json", "tokenizer.json", "model_int8.onnx", "model_fp32.onnx", "model.onnx")) {
                        continue
                    }
                    val outFile = File(staging, fileName)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        return InstalledModelState(false, false, null, null, 0L, "SECURITY_BLOCKED", "Unsafe archive entry.")
                    }
                    FileOutputStream(outFile).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val r = zis.read(buf)
                            if (r <= 0) break
                            totalBytes += r
                            if (totalBytes > MAX_PACKAGE_BYTES) {
                                return InstalledModelState(false, false, null, null, 0L, "TOO_LARGE", "Model package exceeds size limit.")
                            }
                            out.write(buf, 0, r)
                        }
                    }
                }
            }
            installFromLocalDirectory(context, staging, db)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun removeModel(context: Context, modelId: String = DEFAULT_MODEL_ID, db: LifeLensDatabase? = null): Boolean {
        val targetDir = File(modelsRoot(context), safeDirName(modelId))
        val tmpDir = File(modelsRoot(context), "${safeDirName(modelId)}.tmp")
        tmpDir.deleteRecursively()
        val deleted = if (targetDir.exists()) targetDir.deleteRecursively() else false
        db?.modelRegistryDao()?.getById(modelId)?.let { existing ->
            db.modelRegistryDao().upsert(existing.copy(installationStatus = "REMOVED"))
        }
        return deleted
    }

    fun getVisualInstalledState(
        context: Context,
        modelId: String = DEFAULT_VISUAL_MODEL_ID,
    ): InstalledVisualModelState {
        val modelDir = File(modelsRoot(context), safeDirName(modelId))
        val manifestFile = File(modelDir, "visual_model_manifest.json")
        if (!manifestFile.exists()) {
            return InstalledVisualModelState(false, false, null, null, 0L, "NOT_INSTALLED")
        }
        val manifest = runCatching {
            VisualModelManifest.fromJson(JSONObject(manifestFile.readText(Charsets.UTF_8)))
        }.getOrNull() ?: return InstalledVisualModelState(
            false,
            false,
            null,
            modelDir,
            dirSize(modelDir),
            "CORRUPTED_MANIFEST",
            "Visual model manifest is invalid.",
        )

        val visionOnnx = File(modelDir, manifest.visionOnnxFile)
        val textOnnx = File(modelDir, manifest.textOnnxFile)
        val tok = File(modelDir, manifest.tokenizerFile)
        val pre = File(modelDir, manifest.preprocessorFile)
        if (!visionOnnx.exists() || !textOnnx.exists() || !tok.exists() || !pre.exists()) {
            return InstalledVisualModelState(
                false,
                false,
                manifest,
                modelDir,
                dirSize(modelDir),
                "INCOMPLETE",
                "Visual model encoders, tokenizer, or preprocessor config missing.",
            )
        }
        val ok = sha256File(visionOnnx).equals(manifest.visionOnnxSha256, ignoreCase = true) &&
            sha256File(textOnnx).equals(manifest.textOnnxSha256, ignoreCase = true) &&
            sha256File(tok).equals(manifest.tokenizerSha256, ignoreCase = true) &&
            sha256File(pre).equals(manifest.preprocessorSha256, ignoreCase = true)
        if (!ok) {
            return InstalledVisualModelState(
                false,
                false,
                manifest,
                modelDir,
                dirSize(modelDir),
                "CHECKSUM_MISMATCH",
                "Visual model asset integrity check failed.",
            )
        }
        return InstalledVisualModelState(
            installed = true,
            compatible = manifest.dimension > 0 && manifest.modality == "visual" && manifest.imageSize == 224,
            manifest = manifest,
            modelDir = modelDir,
            storageBytes = dirSize(modelDir),
            status = "INSTALLED",
        )
    }

    fun installVisualFromLocalDirectory(
        context: Context,
        sourceDir: File,
        db: LifeLensDatabase? = null,
    ): InstalledVisualModelState {
        val manifestFile = File(sourceDir, "visual_model_manifest.json")
        if (!manifestFile.exists()) {
            return InstalledVisualModelState(false, false, null, null, 0L, "INVALID_PACKAGE", "Missing visual_model_manifest.json")
        }
        val manifest = runCatching {
            VisualModelManifest.fromJson(JSONObject(manifestFile.readText(Charsets.UTF_8)))
        }.getOrNull() ?: return InstalledVisualModelState(false, false, null, null, 0L, "INVALID_PACKAGE", "Invalid visual_model_manifest.json")

        val srcVision = File(sourceDir, manifest.visionOnnxFile)
        val srcText = File(sourceDir, manifest.textOnnxFile)
        val srcTok = File(sourceDir, manifest.tokenizerFile)
        val srcPre = File(sourceDir, manifest.preprocessorFile)
        if (!srcVision.exists() || !srcText.exists() || !srcTok.exists() || !srcPre.exists()) {
            return InstalledVisualModelState(false, false, manifest, null, 0L, "INVALID_PACKAGE", "Missing visual model files.")
        }
        val ok = sha256File(srcVision).equals(manifest.visionOnnxSha256, ignoreCase = true) &&
            sha256File(srcText).equals(manifest.textOnnxSha256, ignoreCase = true) &&
            sha256File(srcTok).equals(manifest.tokenizerSha256, ignoreCase = true) &&
            sha256File(srcPre).equals(manifest.preprocessorSha256, ignoreCase = true)
        if (!ok) {
            return InstalledVisualModelState(false, false, manifest, null, 0L, "CHECKSUM_MISMATCH", "Visual package checksum verification failed.")
        }

        val targetDir = File(modelsRoot(context), safeDirName(manifest.modelId))
        val tmpDir = File(modelsRoot(context), "${safeDirName(manifest.modelId)}.tmp")
        tmpDir.deleteRecursively()
        tmpDir.mkdirs()
        try {
            manifestFile.copyTo(File(tmpDir, "visual_model_manifest.json"), overwrite = true)
            srcVision.copyTo(File(tmpDir, manifest.visionOnnxFile), overwrite = true)
            srcText.copyTo(File(tmpDir, manifest.textOnnxFile), overwrite = true)
            srcTok.copyTo(File(tmpDir, manifest.tokenizerFile), overwrite = true)
            srcPre.copyTo(File(tmpDir, manifest.preprocessorFile), overwrite = true)
            targetDir.deleteRecursively()
            if (!tmpDir.renameTo(targetDir)) {
                tmpDir.copyRecursively(targetDir, overwrite = true)
                tmpDir.deleteRecursively()
            }
        } catch (exc: Exception) {
            tmpDir.deleteRecursively()
            return InstalledVisualModelState(false, false, manifest, null, 0L, "INSTALL_ERROR", exc.message)
        }

        db?.modelRegistryDao()?.upsert(
            ModelRegistryEntity(
                modelId = manifest.modelId,
                modelName = manifest.modelName,
                modelRevision = manifest.modelRevision,
                modality = manifest.modality,
                dimension = manifest.dimension,
                quantizationFormat = manifest.quantizationFormat,
                assetChecksum = manifest.visionOnnxSha256,
                compatibilityStatus = "COMPATIBLE",
                installationStatus = "INSTALLED",
            ),
        )
        return getVisualInstalledState(context, manifest.modelId)
    }

    fun importVisualModelZipFromUri(
        context: Context,
        uri: Uri,
        db: LifeLensDatabase? = null,
    ): InstalledVisualModelState {
        val staging = File(context.cacheDir, "visual_model_import_${System.currentTimeMillis()}")
        staging.mkdirs()
        return try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return InstalledVisualModelState(false, false, null, null, 0L, "OPEN_FAILED", "Cannot open visual model package.")
            var totalBytes = 0L
            val canonicalRoot = staging.canonicalPath + File.separator
            val allowed = setOf(
                "visual_model_manifest.json",
                "tokenizer.json",
                "preprocessor_config.json",
                "vision_fp16.onnx",
                "text_fp16.onnx",
                "vision_int8.onnx",
                "text_int8.onnx",
                "vision_fp32.onnx",
                "text_fp32.onnx",
            )
            ZipInputStream(stream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val fileName = File(entry.name).name
                    if (fileName !in allowed) continue
                    val outFile = File(staging, fileName)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        return InstalledVisualModelState(false, false, null, null, 0L, "SECURITY_BLOCKED", "Unsafe archive entry.")
                    }
                    FileOutputStream(outFile).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val r = zis.read(buf)
                            if (r <= 0) break
                            totalBytes += r
                            if (totalBytes > MAX_PACKAGE_BYTES) {
                                return InstalledVisualModelState(false, false, null, null, 0L, "TOO_LARGE", "Visual model package exceeds size limit.")
                            }
                            out.write(buf, 0, r)
                        }
                    }
                }
            }
            installVisualFromLocalDirectory(context, staging, db)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun removeVisualModel(context: Context, modelId: String = DEFAULT_VISUAL_MODEL_ID, db: LifeLensDatabase? = null): Boolean {
        val targetDir = File(modelsRoot(context), safeDirName(modelId))
        val tmpDir = File(modelsRoot(context), "${safeDirName(modelId)}.tmp")
        tmpDir.deleteRecursively()
        val deleted = if (targetDir.exists()) targetDir.deleteRecursively() else false
        db?.modelRegistryDao()?.getById(modelId)?.let { existing ->
            db.modelRegistryDao().upsert(existing.copy(installationStatus = "REMOVED"))
        }
        return deleted
    }

    fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
