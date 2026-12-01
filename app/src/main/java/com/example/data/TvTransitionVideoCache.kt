package com.example.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Background downloader and single-file local cache for the TV transition video.
 *
 * Security & lifecycle invariants:
 * - Downloads only over HTTPS from allowlisted `raw.githubusercontent.com/muitenvn/...` URLs
 *   with manual redirect handling (max 3 hops, re-validating every hop).
 * - Never sends auth tokens or cookies; enforces short timeouts, 3 MB size cap,
 *   MIME check (`video/mp4` / `application/octet-stream`), and ISO BMFF `ftyp` header check.
 * - Writes to a temporary file inside app-private storage and swaps atomically so playback
 *   never sees a partially downloaded or corrupted file.
 * - Checks at most once every 6 hours using `If-None-Match` (ETag) / size comparison.
 * - Never blocks UI and aborts immediately if streaming starts.
 * - Logs strictly under tag `TVVIDEO` (result, HTTP code, bytes only).
 */
object TvTransitionVideoCache {

    const val LOG_TAG = "TVVIDEO"

    const val PRIMARY_VIDEO_URL =
        "https://raw.githubusercontent.com/muitenvn/sever-ravno/main/docs/ravno_tv_transition.mp4"
    private const val FALLBACK_VIDEO_URL =
        "https://raw.githubusercontent.com/muitenvn/Ravno-App/main/docs/ravno_tv_transition.mp4"

    private val SOURCE_URLS = listOf(PRIMARY_VIDEO_URL, FALLBACK_VIDEO_URL)
    private val ALLOWED_HOSTS = setOf("raw.githubusercontent.com")
    private const val ALLOWED_PATH_PREFIX = "/muitenvn/"

    private const val PREFS_NAME = "tv_transition_video_cache_v1"
    private const val KEY_LAST_CHECK_AT_MS = "last_check_at_ms"
    private const val KEY_CACHED_ETAG = "cached_etag"
    private const val KEY_CACHED_SOURCE_URL = "cached_source_url"
    private const val KEY_CACHED_SIZE_BYTES = "cached_size_bytes"

    private const val CACHE_DIR_NAME = "tv_transition"
    private const val CACHE_FILE_NAME = "ravno_tv_transition.mp4"
    private const val TEMP_FILE_NAME = "ravno_tv_transition.mp4.tmp"

    private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours (when valid cache exists)
    private const val NO_CACHE_RETRY_COOLDOWN_MS = 2L * 60L * 1000L // 2 min RAM-only cooldown when no cache yet
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_REDIRECTS = 3
    private const val MIN_VIDEO_BYTES = 1_024L
    private const val MAX_VIDEO_BYTES = 3L * 1024L * 1024L // 3 MB

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isSyncing = AtomicBoolean(false)

    @Volatile
    private var lastNoCacheFailElapsedMs: Long = 0L

    /**
     * Fast, non-blocking local cache lookup used when switching to TV UI.
     * Returns a validated MP4 file if available in app-private cache, or `null` otherwise.
     */
    fun getPlayableVideoFile(context: Context): File? {
        val file = getCacheFile(context.applicationContext)
        if (!file.exists()) return null
        if (isValidMp4File(file)) {
            return file
        }
        runCatching { file.delete() }
        AppLogger.warn(LOG_TAG, "result=purged_corrupt_cache http=0 bytes=0")
        return null
    }

    /**
     * Schedules an asynchronous background sync if the 6-hour check window has elapsed
     * and the app is not currently streaming.
     */
    fun syncIfNeededAsync(
        context: Context,
        isStreaming: () -> Boolean
    ) {
        if (isStreaming()) return
        val appContext = context.applicationContext
        if (!isSyncing.compareAndSet(false, true)) return

        scope.launch {
            val cacheDir = getCacheDir(appContext)
            try {
                cleanupStrayFiles(cacheDir)
                if (isStreaming()) return@launch

                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val cacheFile = File(cacheDir, CACHE_FILE_NAME)
                val hasValidCache = isValidMp4File(cacheFile)
                if (cacheFile.exists() && !hasValidCache) {
                    runCatching { cacheFile.delete() }
                }

                val nowMs = System.currentTimeMillis()
                val lastCheckMs = prefs.getLong(KEY_LAST_CHECK_AT_MS, 0L)
                if (hasValidCache && lastCheckMs > 0L && (nowMs - lastCheckMs) in 0L until CHECK_INTERVAL_MS) {
                    return@launch
                }

                val nowElapsed = android.os.SystemClock.elapsedRealtime()
                if (!hasValidCache && lastNoCacheFailElapsedMs > 0L &&
                    (nowElapsed - lastNoCacheFailElapsedMs) in 0L until NO_CACHE_RETRY_COOLDOWN_MS
                ) {
                    return@launch
                }

                val cachedEtag = prefs.getString(KEY_CACHED_ETAG, null)?.takeIf { it.isNotBlank() }
                val cachedSourceUrl = prefs.getString(KEY_CACHED_SOURCE_URL, null)
                val cachedSizeBytes = prefs.getLong(KEY_CACHED_SIZE_BYTES, -1L)

                var completed = false

                for (sourceUrl in SOURCE_URLS) {
                    if (isStreaming()) break
                    val outcome = fetchFromUrl(
                        sourceUrl = sourceUrl,
                        cacheDir = cacheDir,
                        cacheFile = cacheFile,
                        hasValidCache = hasValidCache,
                        cachedEtag = if (cachedSourceUrl == sourceUrl) cachedEtag else null,
                        cachedSizeBytes = if (cachedSourceUrl == sourceUrl) cachedSizeBytes else -1L,
                        isStreaming = isStreaming
                    )
                    when (outcome) {
                        is FetchOutcome.Updated -> {
                            prefs.edit()
                                .putLong(KEY_LAST_CHECK_AT_MS, nowMs)
                                .putString(KEY_CACHED_ETAG, outcome.etag.orEmpty())
                                .putString(KEY_CACHED_SOURCE_URL, sourceUrl)
                                .putLong(KEY_CACHED_SIZE_BYTES, outcome.bytes)
                                .apply()
                            lastNoCacheFailElapsedMs = 0L
                            AppLogger.info(LOG_TAG, "result=updated http=${outcome.httpCode} bytes=${outcome.bytes}")
                            completed = true
                            break
                        }
                        is FetchOutcome.NotModified -> {
                            prefs.edit()
                                .putLong(KEY_LAST_CHECK_AT_MS, nowMs)
                                .apply()
                            lastNoCacheFailElapsedMs = 0L
                            AppLogger.detail(LOG_TAG, "result=not_modified http=${outcome.httpCode} bytes=${outcome.bytes}")
                            completed = true
                            break
                        }
                        is FetchOutcome.AbortedForStream -> {
                            AppLogger.detail(LOG_TAG, "result=aborted_stream http=0 bytes=0")
                            completed = true
                            break
                        }
                        is FetchOutcome.HttpRejected -> {
                            AppLogger.warn(LOG_TAG, "result=${outcome.reason} http=${outcome.httpCode} bytes=${outcome.bytes}")
                        }
                        is FetchOutcome.NetworkError -> {
                            AppLogger.detail(LOG_TAG, "result=network_error http=0 bytes=0")
                        }
                    }
                }

                if (!completed) {
                    if (hasValidCache) {
                        prefs.edit().putLong(KEY_LAST_CHECK_AT_MS, nowMs).apply()
                    } else {
                        lastNoCacheFailElapsedMs = android.os.SystemClock.elapsedRealtime()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                AppLogger.warn(LOG_TAG, "result=sync_error http=0 bytes=0")
            } finally {
                cleanupStrayFiles(cacheDir)
                isSyncing.set(false)
            }
        }
    }

    private sealed class FetchOutcome {
        data class Updated(val httpCode: Int, val bytes: Long, val etag: String?) : FetchOutcome()
        data class NotModified(val httpCode: Int, val bytes: Long) : FetchOutcome()
        data object AbortedForStream : FetchOutcome()
        data class HttpRejected(val reason: String, val httpCode: Int, val bytes: Long) : FetchOutcome()
        data object NetworkError : FetchOutcome()
    }

    private fun fetchFromUrl(
        sourceUrl: String,
        cacheDir: File,
        cacheFile: File,
        hasValidCache: Boolean,
        cachedEtag: String?,
        cachedSizeBytes: Long,
        isStreaming: () -> Boolean
    ): FetchOutcome {
        if (!isAllowedUrl(sourceUrl)) {
            return FetchOutcome.HttpRejected("blocked_url", 0, 0L)
        }

        var currentUrl = sourceUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        val tmpFile = File(cacheDir, TEMP_FILE_NAME)

        try {
            while (true) {
                if (isStreaming()) return FetchOutcome.AbortedForStream
                if (!isAllowedUrl(currentUrl)) {
                    return FetchOutcome.HttpRejected("blocked_redirect", 0, 0L)
                }

                conn?.disconnect()
                val connection = (URL(currentUrl).openConnection() as? HttpURLConnection)
                    ?: return FetchOutcome.NetworkError
                conn = connection

                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("Accept", "video/mp4")
                if (hasValidCache && !cachedEtag.isNullOrBlank()) {
                    connection.setRequestProperty("If-None-Match", cachedEtag)
                }

                val httpCode = connection.responseCode

                if (httpCode in setOf(301, 302, 303, 307, 308)) {
                    if (redirects >= MAX_REDIRECTS) {
                        return FetchOutcome.HttpRejected("too_many_redirects", httpCode, 0L)
                    }
                    val location = connection.getHeaderField("Location")?.trim()
                    if (location.isNullOrEmpty()) {
                        return FetchOutcome.HttpRejected("empty_redirect", httpCode, 0L)
                    }
                    val resolved = runCatching {
                        URL(URL(currentUrl), location).toExternalForm()
                    }.getOrNull() ?: return FetchOutcome.HttpRejected("invalid_redirect", httpCode, 0L)
                    currentUrl = resolved
                    redirects++
                    continue
                }

                if (httpCode == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    return if (hasValidCache) {
                        FetchOutcome.NotModified(httpCode, cacheFile.length())
                    } else {
                        FetchOutcome.HttpRejected("unexpected_304", httpCode, 0L)
                    }
                }

                if (httpCode != HttpURLConnection.HTTP_OK) {
                    return FetchOutcome.HttpRejected("http_status", httpCode, 0L)
                }

                val contentLength = connection.contentLengthLong
                if (contentLength > MAX_VIDEO_BYTES) {
                    return FetchOutcome.HttpRejected("too_large", httpCode, contentLength)
                }
                if (contentLength in 0L until MIN_VIDEO_BYTES) {
                    return FetchOutcome.HttpRejected("too_small", httpCode, contentLength)
                }

                val mimeType = connection.contentType
                    ?.substringBefore(';')
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()
                if (!isAcceptableContentType(mimeType)) {
                    val safeMime = mimeType.filter { it.isLetterOrDigit() || it == '/' || it == '-' || it == '.' }.take(32)
                    return FetchOutcome.HttpRejected("invalid_mime_$safeMime", httpCode, contentLength.coerceAtLeast(0L))
                }

                val responseEtag = connection.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                if (hasValidCache) {
                    val etagMatched = responseEtag != null && cachedEtag != null && responseEtag == cachedEtag
                    val sizeFallbackMatched = responseEtag == null &&
                        contentLength > 0L &&
                        cachedSizeBytes > 0L &&
                        contentLength == cachedSizeBytes &&
                        cacheFile.length() == contentLength
                    if (etagMatched || sizeFallbackMatched) {
                        return FetchOutcome.NotModified(httpCode, cacheFile.length())
                    }
                }

                if (tmpFile.exists()) {
                    runCatching { tmpFile.delete() }
                }
                cacheDir.mkdirs()

                var totalRead = 0L
                val buffer = ByteArray(16 * 1024)
                connection.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        while (true) {
                            if (isStreaming()) {
                                runCatching { tmpFile.delete() }
                                return FetchOutcome.AbortedForStream
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            totalRead += read
                            if (totalRead > MAX_VIDEO_BYTES) {
                                runCatching { tmpFile.delete() }
                                return FetchOutcome.HttpRejected("exceeded_max_size", httpCode, totalRead)
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                        runCatching { output.fd.sync() }
                    }
                }

                if (totalRead < MIN_VIDEO_BYTES) {
                    runCatching { tmpFile.delete() }
                    return FetchOutcome.HttpRejected("too_small", httpCode, totalRead)
                }
                if (contentLength > 0L && totalRead != contentLength) {
                    runCatching { tmpFile.delete() }
                    return FetchOutcome.HttpRejected("incomplete", httpCode, totalRead)
                }
                if (!isValidMp4File(tmpFile)) {
                    runCatching { tmpFile.delete() }
                    return FetchOutcome.HttpRejected("invalid_mp4", httpCode, totalRead)
                }
                if (isStreaming()) {
                    runCatching { tmpFile.delete() }
                    return FetchOutcome.AbortedForStream
                }

                if (!atomicReplace(tmpFile, cacheFile)) {
                    runCatching { tmpFile.delete() }
                    return FetchOutcome.HttpRejected("rename_failed", httpCode, totalRead)
                }

                return FetchOutcome.Updated(httpCode, totalRead, responseEtag)
            }
        } catch (ce: CancellationException) {
            runCatching { tmpFile.delete() }
            throw ce
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            return FetchOutcome.NetworkError
        } finally {
            runCatching { conn?.disconnect() }
            if (tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    private fun isAllowedUrl(urlString: String): Boolean {
        val uri = runCatching { URI(urlString) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (host !in ALLOWED_HOSTS) return false
        if (uri.port != -1 && uri.port != 443) return false
        val rawPath = uri.rawPath ?: return false
        if (!rawPath.startsWith(ALLOWED_PATH_PREFIX)) return false
        if (rawPath.contains("..") || rawPath.contains('\\')) return false
        if (!uri.rawQuery.isNullOrEmpty()) return false
        return true
    }

    private fun isAcceptableContentType(mimeType: String): Boolean {
        return mimeType == "video/mp4" || mimeType == "application/octet-stream"
    }

    /**
     * Validates MP4 container structure:
     * - File size within [MIN_VIDEO_BYTES, MAX_VIDEO_BYTES].
     * - Leading ISO BMFF `ftyp` box (bytes 0..3 big-endian size >= 16, bytes 4..7 == "ftyp",
     *   bytes 8..11 printable ASCII major brand).
     */
    internal fun isValidMp4File(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val length = file.length()
        if (length !in MIN_VIDEO_BYTES..MAX_VIDEO_BYTES) return false

        val header = ByteArray(16)
        val read = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(-1)
        if (read < 12) return false

        val boxSize = ((header[0].toLong() and 0xFFL) shl 24) or
            ((header[1].toLong() and 0xFFL) shl 16) or
            ((header[2].toLong() and 0xFFL) shl 8) or
            (header[3].toLong() and 0xFFL)
        if (boxSize < 16L || boxSize > minOf(length, 4096L)) return false

        val isFtyp = header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        if (!isFtyp) return false

        for (i in 8..11) {
            val ch = header[i].toInt() and 0xFF
            if (ch !in 0x20..0x7E) return false
        }
        return true
    }

    private fun atomicReplace(tempFile: File, targetFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val moved = runCatching {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
                true
            }.getOrElse {
                runCatching {
                    Files.move(
                        tempFile.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                    true
                }.getOrDefault(false)
            }
            if (moved) return true
        }
        return tempFile.renameTo(targetFile)
    }

    private fun getCacheDir(appContext: Context): File = File(appContext.filesDir, CACHE_DIR_NAME)

    private fun getCacheFile(appContext: Context): File = File(getCacheDir(appContext), CACHE_FILE_NAME)

    private fun cleanupStrayFiles(cacheDir: File) {
        if (!cacheDir.exists() || !cacheDir.isDirectory) return
        val children = cacheDir.listFiles() ?: return
        for (child in children) {
            if (child.name != CACHE_FILE_NAME) {
                runCatching { child.deleteRecursively() }
            }
        }
    }
}
