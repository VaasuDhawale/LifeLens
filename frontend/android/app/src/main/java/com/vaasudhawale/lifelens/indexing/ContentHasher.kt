package com.vaasudhawale.lifelens.indexing

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.vaasudhawale.lifelens.storage.SecureStreamReader
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

sealed class HashResult {
    data class Success(val sha256: String, val bytesRead: Long) : HashResult()
    data class Failure(val code: String, val message: String, val retryable: Boolean) : HashResult()
}

object ContentHasher {
    private const val BUFFER_SIZE = 8 * 1024

    fun hashBytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hashStream(
        input: InputStream,
        expectedSizeBytes: Long = -1L,
        maxFileBytes: Long = SecureStreamReader.DEFAULT_MAX_FILE_BYTES,
        cancellation: AtomicBoolean? = null,
    ): HashResult {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L

        return try {
            while (true) {
                if (cancellation?.get() == true) {
                    return HashResult.Failure("CANCELLED", "Hashing cancelled.", retryable = false)
                }
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxFileBytes) {
                    return HashResult.Failure("FILE_TOO_LARGE", "File exceeds the hashing size limit.", retryable = false)
                }
                digest.update(buffer, 0, read)
            }
            if (expectedSizeBytes >= 0 && total != expectedSizeBytes) {
                return HashResult.Failure(
                    "FILE_CHANGED",
                    "File size changed while hashing.",
                    retryable = true,
                )
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            HashResult.Success(hex, total)
        } catch (_: SecurityException) {
            HashResult.Failure("PERMISSION_REVOKED", "Permission revoked during hashing.", retryable = false)
        } catch (_: Exception) {
            HashResult.Failure("HASH_IO_ERROR", "Unable to read file stream for hashing.", retryable = true)
        }
    }

    fun hashContentUri(
        context: Context,
        uri: Uri,
        expectedSizeBytes: Long = -1L,
        maxFileBytes: Long = SecureStreamReader.DEFAULT_MAX_FILE_BYTES,
        cancellation: AtomicBoolean? = null,
    ): HashResult {
        if (expectedSizeBytes > maxFileBytes) {
            return HashResult.Failure("FILE_TOO_LARGE", "File exceeds the hashing size limit.", retryable = false)
        }
        return try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return HashResult.Failure("UNAVAILABLE", "Content provider returned an empty stream.", retryable = true)
            val result = stream.use { input ->
                hashStream(input, expectedSizeBytes, maxFileBytes, cancellation)
            }
            if (result is HashResult.Success && expectedSizeBytes >= 0) {
                val postSize = querySize(context, uri)
                if (postSize != null && postSize != result.bytesRead) {
                    return HashResult.Failure("FILE_CHANGED", "File modified during hashing.", retryable = true)
                }
            }
            result
        } catch (_: SecurityException) {
            HashResult.Failure("PERMISSION_REVOKED", "Permission denied while opening file.", retryable = false)
        } catch (_: FileNotFoundException) {
            HashResult.Failure("MISSING", "File no longer exists.", retryable = false)
        } catch (_: Exception) {
            HashResult.Failure("HASH_OPEN_ERROR", "Unable to open file for hashing.", retryable = true)
        }
    }

    private fun querySize(context: Context, uri: Uri): Long? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        }.getOrNull()
    }
}
