package com.vaasudhawale.lifelens.networking

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

data class RemoteHttpResult(
    val statusCode: Int,
    val bodyBytes: ByteArray,
    val contentType: String?,
    val error: String? = null,
) {
    fun asJson(): JSONObject? = runCatching { JSONObject(String(bodyBytes, Charsets.UTF_8)) }.getOrNull()
}

data class RemoteDownloadResult(
    val statusCode: Int,
    val bytesWritten: Long,
    val contentType: String?,
    val sha256Header: String? = null,
    val modifiedAtHeader: String? = null,
    val error: String? = null,
)

/**
 * Native HTTPS client for authenticated laptop communication.
 * Enforces HTTPS for non-loopback hosts and uses platform TLS verification (never bypassed).
 */
object SecureLaptopClient {
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val MAX_JSON_BYTES = 4 * 1024 * 1024
    private const val MAX_PREVIEW_BYTES = 12 * 1024 * 1024

    fun validateAndNormalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        val parsed = URL(trimmed)
        val protocol = parsed.protocol.lowercase()
        val host = parsed.host.lowercase()
        val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1"
        require(protocol == "https" || (protocol == "http" && isLoopback)) {
            "Remote laptop connections must use HTTPS."
        }
        require(host.isNotBlank() && parsed.userInfo == null) {
            "Invalid laptop server URL."
        }
        return trimmed
    }

    fun requestPairingApproval(
        baseUrl: String,
        challengeId: String,
        code: String,
    ): RemoteHttpResult {
        val cleanUrl = validateAndNormalizeBaseUrl(baseUrl)
        val body = JSONObject().apply {
            put("challenge_id", challengeId.trim())
            put("code", code.trim())
        }.toString()
        return executeJson("POST", "$cleanUrl/api/v1/remote/pair/request", body, token = null)
    }

    fun pollPairingStatus(
        context: Context,
        baseUrl: String,
        challengeId: String,
        displayName: String,
    ): PairedLaptopRecord? {
        val cleanUrl = validateAndNormalizeBaseUrl(baseUrl)
        val res = executeJson("GET", "$cleanUrl/api/v1/remote/pair/status/${urlEncode(challengeId)}", null, token = null)
        if (res.statusCode != 200) return null
        val json = res.asJson() ?: return null
        if (json.optString("status") != "approved") return null
        val token = json.optString("token")
        val deviceId = json.optString("device_id")
        if (!token.startsWith("ll_") || deviceId.isBlank()) return null

        val scopesArr = json.optJSONArray("scopes")
        val scopes = buildList {
            if (scopesArr != null) {
                for (i in 0 until scopesArr.length()) add(scopesArr.optString(i))
            }
        }
        val laptopId = "lap_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val now = System.currentTimeMillis()
        val record = PairedLaptopRecord(
            laptopId = laptopId,
            displayName = displayName.trim().ifBlank { json.optString("device_name", "My Laptop") },
            baseUrl = cleanUrl,
            deviceId = deviceId,
            scopes = scopes,
            connectionState = LaptopConnectionState.CONNECTED.wireName,
            pairedAt = now,
            lastConnectedAt = now,
        )
        CredentialStore.savePairedLaptop(context, record, token)
        return record
    }

    fun fetchCapabilities(context: Context, laptopId: String): RemoteHttpResult {
        val record = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return RemoteHttpResult(404, ByteArray(0), null, "Laptop not paired.")
        val token = CredentialStore.getToken(context, laptopId)
            ?: return RemoteHttpResult(401, ByteArray(0), null, "Missing device credential.")
        val res = executeJson("GET", "${record.baseUrl}/api/v1/remote/capabilities", null, token)
        updateConnectionFromHttp(context, laptopId, res.statusCode)
        return res
    }

    fun searchLaptop(
        context: Context,
        laptopId: String,
        query: String,
        mode: String = "hybrid",
        limit: Int = 20,
        offset: Int = 0,
        threshold: Double = 0.25,
        sourceId: String? = null,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): RemoteHttpResult {
        if (cancellation.get()) return RemoteHttpResult(0, ByteArray(0), null, "Cancelled")
        val record = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return RemoteHttpResult(404, ByteArray(0), null, "Laptop not paired.")
        val token = CredentialStore.getToken(context, laptopId)
            ?: return RemoteHttpResult(401, ByteArray(0), null, "Missing device credential.")

        val url = buildString {
            append(record.baseUrl).append("/api/v1/remote/search")
            append("?q=").append(urlEncode(query))
            append("&mode=").append(urlEncode(mode))
            append("&limit=").append(limit.coerceIn(1, 50))
            append("&offset=").append(offset.coerceAtLeast(0))
            append("&threshold=").append(threshold.coerceIn(0.0, 1.0))
            if (!sourceId.isNullOrBlank()) append("&source_id=").append(urlEncode(sourceId))
        }
        val res = execute("GET", url, null, token, MAX_JSON_BYTES, cancellation, readTimeoutMs)
        updateConnectionFromHttp(context, laptopId, res.statusCode)
        return res
    }

    fun searchLaptopSimilarImage(
        context: Context,
        laptopId: String,
        imageBytes: ByteArray,
        fileName: String,
        limit: Int = 20,
        threshold: Double = 0.25,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): RemoteHttpResult {
        if (cancellation.get()) return RemoteHttpResult(0, ByteArray(0), null, "Cancelled")
        val record = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return RemoteHttpResult(404, ByteArray(0), null, "Laptop not paired.")
        val token = CredentialStore.getToken(context, laptopId)
            ?: return RemoteHttpResult(401, ByteArray(0), null, "Missing device credential.")
        if (imageBytes.isEmpty()) return RemoteHttpResult(400, ByteArray(0), null, "Empty image.")

        val cleanName = File(fileName).name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "query.png" }
        val urlString = "${record.baseUrl}/api/v1/remote/search/similar?limit=${limit.coerceIn(1, 50)}&threshold=${threshold.coerceIn(0.0, 1.0)}"
        val boundary = "----LifeLensBoundary${UUID.randomUUID().toString().replace("-", "")}"
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                useCaches = false
                doOutput = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            val headerBytes = (
                "--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"image\"; filename=\"$cleanName\"\r\n" +
                    "Content-Type: application/octet-stream\r\n\r\n"
                ).toByteArray(Charsets.UTF_8)
            val footerBytes = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            conn.outputStream.use { out ->
                out.write(headerBytes)
                out.write(imageBytes)
                out.write(footerBytes)
                out.flush()
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { readBounded(it, MAX_JSON_BYTES, cancellation) } ?: ByteArray(0)
            updateConnectionFromHttp(context, laptopId, code)
            RemoteHttpResult(code, bytes, conn.contentType)
        } catch (exc: Exception) {
            updateConnectionFromHttp(context, laptopId, 0)
            RemoteHttpResult(0, ByteArray(0), null, exc.message ?: "Similar image search failed.")
        } finally {
            conn?.disconnect()
        }
    }

    fun fetchFileMetadata(
        context: Context,
        laptopId: String,
        fileId: String,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): RemoteHttpResult {
        if (cancellation.get()) return RemoteHttpResult(0, ByteArray(0), null, "Cancelled")
        val record = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return RemoteHttpResult(404, ByteArray(0), null, "Laptop not paired.")
        val token = CredentialStore.getToken(context, laptopId)
            ?: return RemoteHttpResult(401, ByteArray(0), null, "Missing device credential.")
        val res = executeJson("GET", "${record.baseUrl}/api/v1/remote/files/${urlEncode(fileId)}/metadata", null, token, cancellation)
        updateConnectionFromHttp(context, laptopId, res.statusCode)
        return res
    }

    fun downloadRemoteFile(
        context: Context,
        laptopId: String,
        fileId: String,
        destFile: File,
        maxBytes: Long = 50L * 1024L * 1024L,
        cancellation: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): RemoteDownloadResult {
        if (cancellation.get()) return RemoteDownloadResult(0, 0L, null, error = "Cancelled")
        val record = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return RemoteDownloadResult(404, 0L, null, error = "Laptop not paired.")
        val token = CredentialStore.getToken(context, laptopId)
            ?: return RemoteDownloadResult(401, 0L, null, error = "Missing device credential.")

        var conn: HttpURLConnection? = null
        return try {
            val url = URL("${record.baseUrl}/api/v1/remote/files/${urlEncode(fileId)}/download")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 30_000
                useCaches = false
                setRequestProperty("Authorization", "Bearer $token")
            }
            val code = conn.responseCode
            updateConnectionFromHttp(context, laptopId, code)
            if (code !in 200..299) {
                val errBody = conn.errorStream?.use { readBounded(it, MAX_JSON_BYTES, cancellation) }
                val errMsg = errBody?.let { String(it, Charsets.UTF_8) } ?: "HTTP $code"
                return RemoteDownloadResult(code, 0L, conn.contentType, error = errMsg)
            }
            val contentLength = conn.contentLengthLong
            if (contentLength > maxBytes) {
                return RemoteDownloadResult(413, 0L, conn.contentType, error = "Remote file exceeds download size limit.")
            }
            val shaHeader = conn.getHeaderField("X-Content-SHA256")
            val modHeader = conn.getHeaderField("X-Source-Modified-At")
            destFile.parentFile?.mkdirs()
            var written = 0L
            conn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        if (cancellation.get()) {
                            return RemoteDownloadResult(0, written, conn.contentType, error = "Cancelled")
                        }
                        val read = input.read(buf)
                        if (read <= 0) break
                        written += read
                        if (written > maxBytes) {
                            return RemoteDownloadResult(413, written, conn.contentType, error = "Download exceeded maximum allowed bytes.")
                        }
                        output.write(buf, 0, read)
                        onProgress?.invoke(written, contentLength)
                    }
                    output.flush()
                }
            }
            RemoteDownloadResult(code, written, conn.contentType, shaHeader, modHeader)
        } catch (exc: Exception) {
            updateConnectionFromHttp(context, laptopId, 0)
            RemoteDownloadResult(0, 0L, null, error = exc.message ?: "Download failed.")
        } finally {
            conn?.disconnect()
        }
    }

    fun fetchRemotePreview(
        context: Context,
        laptopId: String,
        fileId: String,
        thumbnail: Boolean = false,
    ): RemoteHttpResult {
        val record = CredentialStore.listPairedLaptops(context).firstOrNull { it.laptopId == laptopId }
            ?: return RemoteHttpResult(404, ByteArray(0), null, "Laptop not paired.")
        val token = CredentialStore.getToken(context, laptopId)
            ?: return RemoteHttpResult(401, ByteArray(0), null, "Missing device credential.")
        val endpoint = if (thumbnail) "thumbnail" else "preview"
        val res = executeBinary("GET", "${record.baseUrl}/api/v1/remote/files/${urlEncode(fileId)}/$endpoint", token, MAX_PREVIEW_BYTES)
        updateConnectionFromHttp(context, laptopId, res.statusCode)
        return res
    }

    fun toDataUrl(result: RemoteHttpResult): String? {
        if (result.statusCode != 200 || result.bodyBytes.isEmpty()) return null
        val mime = result.contentType?.substringBefore(';')?.trim().orEmpty().ifBlank { "application/octet-stream" }
        val b64 = Base64.encodeToString(result.bodyBytes, Base64.NO_WRAP)
        return "data:$mime;base64,$b64"
    }

    private fun updateConnectionFromHttp(context: Context, laptopId: String, code: Int) {
        when (code) {
            200 -> CredentialStore.updateState(context, laptopId, LaptopConnectionState.CONNECTED, System.currentTimeMillis())
            401 -> CredentialStore.updateState(context, laptopId, LaptopConnectionState.ACCESS_REVOKED)
            403 -> CredentialStore.updateState(context, laptopId, LaptopConnectionState.ACCESS_REVOKED)
            0 -> CredentialStore.updateState(context, laptopId, LaptopConnectionState.SERVER_UNAVAILABLE)
        }
    }

    private fun executeJson(
        method: String,
        urlString: String,
        bodyJson: String?,
        token: String?,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): RemoteHttpResult {
        return execute(method, urlString, bodyJson, token, MAX_JSON_BYTES, cancellation)
    }

    private fun executeBinary(
        method: String,
        urlString: String,
        token: String?,
        maxBytes: Int,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): RemoteHttpResult {
        return execute(method, urlString, null, token, maxBytes, cancellation)
    }

    private fun execute(
        method: String,
        urlString: String,
        bodyJson: String?,
        token: String?,
        maxBytes: Int,
        cancellation: AtomicBoolean,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): RemoteHttpResult {
        if (cancellation.get()) return RemoteHttpResult(0, ByteArray(0), null, "Cancelled")
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            conn = (url.openConnection() as HttpURLConnection).apply {
                if (this is HttpsURLConnection) {
                    // Use default platform SSLSocketFactory and HostnameVerifier (no bypass).
                }
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                useCaches = false
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
                if (bodyJson != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    val bytes = bodyJson.toByteArray(Charsets.UTF_8)
                    setFixedLengthStreamingMode(bytes.size)
                    outputStream.use { it.write(bytes) }
                }
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { readBounded(it, maxBytes, cancellation) } ?: ByteArray(0)
            RemoteHttpResult(code, bytes, conn.contentType)
        } catch (exc: Exception) {
            RemoteHttpResult(0, ByteArray(0), null, exc.message ?: "Connection failed.")
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Int, cancellation: AtomicBoolean): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (!cancellation.get()) {
            val r = input.read(buf)
            if (r <= 0) break
            total += r
            if (total > maxBytes) {
                throw IllegalStateException("Remote response exceeded size limit.")
            }
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
