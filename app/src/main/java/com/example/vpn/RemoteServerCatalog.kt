package com.example.vpn

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import com.squareup.moshi.JsonReader
import okio.Buffer
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ProxyFeedSource(
    val id: String,
    val type: String, // "plain_ip_port" | "geonode_json"
    val protocol: String, // "http" | "socks5" | "auto"
    val urlTemplate: String
)

data class RemoteServerCatalogData(
    val schemaVersion: Int,
    val updatedAt: String,
    val bypassServers: List<ServerLocation>,
    val proxyServers: List<ServerLocation>,
    val proxySources: List<ProxyFeedSource>,
    val sourceLabel: String
)

enum class CatalogDataOrigin {
    GITHUB,
    LOCAL_CACHE,
    BUILT_IN
}

enum class CatalogFetchFailureReason {
    NO_NETWORK,
    UNREACHABLE_OR_TIMEOUT,
    INVALID_DATA
}

sealed class CatalogFetchResult {
    data class Success(
        val rawJson: String,
        val catalog: RemoteServerCatalogData
    ) : CatalogFetchResult()

    data class Failure(
        val reason: CatalogFetchFailureReason
    ) : CatalogFetchResult()
}

/**
 * Tải & lưu đệm danh sách máy chủ tách biệt (Bypass riêng, Proxy riêng + nguồn quét Proxy)
 * từ file dữ liệu JSON tĩnh trên GitHub Pages / GitHub Raw của dự án Ravno.
 * Chỉ đọc dữ liệu cấu hình JSON thuần, tuyệt đối không tải hay thực thi mã.
 */
object RemoteServerCatalog {

    const val SEVER_RAVNO_RAW_CATALOG_URL = "https://raw.githubusercontent.com/muitenvn/sever-ravno/main/docs/servers.json"
    const val SEVER_RAVNO_PAGES_CATALOG_URL = "https://muitenvn.github.io/sever-ravno/servers.json"
    const val GITHUB_PAGES_CATALOG_URL = "https://muitenvn.github.io/Ravno-App/servers.json"
    const val GITHUB_RAW_CATALOG_URL = "https://raw.githubusercontent.com/muitenvn/Ravno-App/main/docs/servers.json"

    private const val PREFS_NAME = "cloudplay_servers"
    private const val KEY_REMOTE_CATALOG_JSON = "remote_server_catalog_json_v1"
    private const val KEY_REMOTE_CATALOG_SOURCE = "remote_server_catalog_source_v1"
    private const val KEY_REMOTE_CATALOG_SYNCED_AT = "remote_server_catalog_synced_at_v1"

    const val LOG_TAG_SERVER_CATALOG = "SERVER-CATALOG"
    const val AUTO_SYNC_CATALOG_INTERVAL_MS = 2L * 60L * 60L * 1000L // 2 giờ
    const val STALE_CATALOG_AGE_MS = 4L * 60L * 60L * 1000L // 4 giờ (làm mới nền)
    const val OUTDATED_WARNING_AGE_MS = 3L * 24L * 60L * 60L * 1000L // 3 ngày (nhắc nhẹ UI)
    const val STALE_RETRY_COOLDOWN_MS = 15L * 60L * 1000L // 15 phút khi dữ liệu đang cũ >4h

    fun parseUpdatedAtEpochMs(rawIso: String?): Long {
        val text = rawIso?.trim().orEmpty()
        if (text.isBlank()) return 0L
        val patterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(text)
                if (parsed != null && parsed.time > 0L) {
                    return parsed.time
                }
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    fun resolveEffectiveUpdatedAtMs(updatedAtIso: String?, fallbackSyncMs: Long): Long {
        val parsed = parseUpdatedAtEpochMs(updatedAtIso)
        return if (parsed > 0L) parsed else fallbackSyncMs.coerceAtLeast(0L)
    }

    fun isCatalogStale(
        updatedAtIso: String?,
        fallbackSyncMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val effectiveMs = resolveEffectiveUpdatedAtMs(updatedAtIso, fallbackSyncMs)
        return effectiveMs > 0L && (nowMs - effectiveMs) > STALE_CATALOG_AGE_MS
    }

    fun isCatalogOutdatedWarning(
        updatedAtIso: String?,
        fallbackSyncMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val effectiveMs = resolveEffectiveUpdatedAtMs(updatedAtIso, fallbackSyncMs)
        return effectiveMs > 0L && (nowMs - effectiveMs) > OUTDATED_WARNING_AGE_MS
    }

    fun shouldKeepExistingOverIncoming(
        existingUpdatedAtIso: String?,
        incomingUpdatedAtIso: String?,
        existingCount: Int,
        incomingCount: Int
    ): Boolean {
        if (existingCount <= 0) return false
        if (incomingCount <= 0) return true
        val existingMs = parseUpdatedAtEpochMs(existingUpdatedAtIso)
        val incomingMs = parseUpdatedAtEpochMs(incomingUpdatedAtIso)
        return existingMs > 0L && incomingMs > 0L && incomingMs < existingMs
    }

    fun getCatalogAgeMinutes(
        updatedAtIso: String?,
        fallbackSyncMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val effectiveMs = resolveEffectiveUpdatedAtMs(updatedAtIso, fallbackSyncMs)
        if (effectiveMs <= 0L) return -1L
        val diffMs = (nowMs - effectiveMs).coerceAtLeast(0L)
        return diffMs / 60_000L
    }

    fun formatUpdatedAtForDisplay(updatedAtIso: String?, fallbackSyncMs: Long): String? {
        val effectiveMs = resolveEffectiveUpdatedAtMs(updatedAtIso, fallbackSyncMs)
        if (effectiveMs <= 0L) return null
        return try {
            val sdf = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).apply {
                timeZone = TimeZone.getDefault()
            }
            sdf.format(Date(effectiveMs))
        } catch (_: Exception) {
            updatedAtIso?.takeIf { it.isNotBlank() }
        }
    }

    val DEFAULT_PROXY_SOURCES: List<ProxyFeedSource> = listOf(
        ProxyFeedSource(
            id = "proxyscrape_v4_json",
            type = "proxyscrape_v4_json",
            protocol = "http",
            urlTemplate = "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=http&proxy_format=ipport&format=json&timeout=5000"
        ),
        ProxyFeedSource(
            id = "proxifly_http_json",
            type = "proxifly_json",
            protocol = "http",
            urlTemplate = "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/http/data.json"
        ),
        ProxyFeedSource(
            id = "geonode_json",
            type = "geonode_json",
            protocol = "http",
            urlTemplate = "https://proxylist.geonode.com/api/proxy-list?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=http"
        ),
        ProxyFeedSource(
            id = "proxyscrape_http",
            type = "plain_ip_port",
            protocol = "http",
            urlTemplate = "https://api.proxyscrape.com/v2/?request=displayproxies&protocol=http&timeout=5000&country={country}&ssl=all&anonymity=all"
        ),
        ProxyFeedSource(
            id = "monosans_http",
            type = "plain_ip_port",
            protocol = "http",
            urlTemplate = "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt"
        ),
        ProxyFeedSource(
            id = "thespeedx_http",
            type = "plain_ip_port",
            protocol = "http",
            urlTemplate = "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt"
        )
    )

    internal data class FetchedSourceCandidate(
        val priorityIndex: Int,
        val rawJson: String,
        val catalog: RemoteServerCatalogData,
        val updatedAtMs: Long
    )

    internal fun selectNewestCandidate(
        candidates: List<FetchedSourceCandidate>
    ): Pair<FetchedSourceCandidate, List<FetchedSourceCandidate>> {
        val best = candidates.minWithOrNull(
            compareByDescending<FetchedSourceCandidate> { it.updatedAtMs }
                .thenBy { it.priorityIndex }
        ) ?: candidates.first()
        val lagging = candidates.filter { cand ->
            cand !== best &&
                best.updatedAtMs > 0L &&
                cand.updatedAtMs > 0L &&
                cand.updatedAtMs < best.updatedAtMs
        }
        return best to lagging
    }

    suspend fun fetchFromGitHub(
        timeoutMs: Int = 4500,
        bustCache: Boolean = false
    ): Pair<String, RemoteServerCatalogData>? {
        return when (val res = fetchFromGitHubDetailed(timeoutMs, bustCache = bustCache)) {
            is CatalogFetchResult.Success -> res.rawJson to res.catalog
            is CatalogFetchResult.Failure -> null
        }
    }

    suspend fun fetchFromGitHubDetailed(
        timeoutMs: Int = 4500,
        bustCache: Boolean = false
    ): CatalogFetchResult =
        withContext(Dispatchers.IO) {
            val urls = listOf(
                "sever-ravno Raw" to SEVER_RAVNO_RAW_CATALOG_URL,
                "sever-ravno Pages" to SEVER_RAVNO_PAGES_CATALOG_URL,
                "GitHub Pages" to GITHUB_PAGES_CATALOG_URL,
                "GitHub Raw" to GITHUB_RAW_CATALOG_URL
            )
            val cacheBustSuffix = if (bustCache) "?t=${System.currentTimeMillis() / 1000L}" else ""
            val anyDownloaded = java.util.concurrent.atomic.AtomicBoolean(false)
            val candidates = coroutineScope {
                urls.mapIndexed { idx, (label, urlStr) ->
                    async {
                        try {
                            val finalUrl = if (cacheBustSuffix.isNotEmpty()) "$urlStr$cacheBustSuffix" else urlStr
                            val raw = downloadText(finalUrl, timeoutMs) ?: return@async null
                            anyDownloaded.set(true)
                            val parsed = parseCatalogJson(raw, sourceLabel = label) ?: return@async null
                            if (parsed.bypassServers.isEmpty()) {
                                com.example.data.AppLogger.warn(
                                    LOG_TAG_SERVER_CATALOG,
                                    "Mirror '$label' returned empty bypassServers (updatedAt=${parsed.updatedAt.ifBlank { "none" }}); ignoring"
                                )
                            }
                            if (parsed.bypassServers.isNotEmpty() || parsed.proxyServers.isNotEmpty()) {
                                FetchedSourceCandidate(
                                    priorityIndex = idx,
                                    rawJson = raw,
                                    catalog = parsed,
                                    updatedAtMs = parseUpdatedAtEpochMs(parsed.updatedAt)
                                )
                            } else {
                                null
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            if (candidates.isEmpty()) {
                return@withContext CatalogFetchResult.Failure(
                    if (anyDownloaded.get()) CatalogFetchFailureReason.INVALID_DATA
                    else CatalogFetchFailureReason.UNREACHABLE_OR_TIMEOUT
                )
            }

            // Chọn nguồn MỚI NHẤT theo updatedAt; nếu bằng nhau giữ đúng thứ tự ưu tiên ban đầu
            val (best, lagging) = selectNewestCandidate(candidates)
            for (staleMirror in lagging) {
                com.example.data.AppLogger.warn(
                    LOG_TAG_SERVER_CATALOG,
                    "Lagging mirror detected: ${staleMirror.catalog.sourceLabel} (updatedAt=${staleMirror.catalog.updatedAt.ifBlank { "none" }}) < ${best.catalog.sourceLabel} (updatedAt=${best.catalog.updatedAt.ifBlank { "none" }})"
                )
            }

            com.example.data.AppLogger.info(
                "VPN_CATALOG",
                "Picked newest catalog: ${best.catalog.sourceLabel} (updatedAt=${best.catalog.updatedAt.ifBlank { "none" }}, ok=${candidates.size}/${urls.size}, bust=$bustCache)"
            )
            CatalogFetchResult.Success(best.rawJson, best.catalog)
        }

    private fun downloadText(urlStr: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = (timeoutMs + 1500).coerceAtMost(6500)
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache, no-store")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", "Ravno-Android/1.0")
            }
            if (conn.responseCode != 200) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                var total = 0
                while (true) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > 512 * 1024) return null // Giới hạn an toàn 512KB
                    sb.append(buf, 0, read)
                }
                sb.toString()
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    fun parseCatalogJson(rawJson: String, sourceLabel: String = "GitHub"): RemoteServerCatalogData? {
        if (rawJson.isBlank()) return null
        return try {
            var schemaVersion = 1
            var updatedAt = ""
            var bypassServers = emptyList<ServerLocation>()
            var proxyServers = emptyList<ServerLocation>()
            var proxySources = emptyList<ProxyFeedSource>()

            JsonReader.of(Buffer().writeUtf8(rawJson)).use { reader ->
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "schemaVersion" -> {
                            if (reader.peek() == JsonReader.Token.NUMBER) {
                                schemaVersion = reader.nextInt()
                            } else {
                                reader.skipValue()
                            }
                        }
                        "updatedAt" -> {
                            updatedAt = if (reader.peek() == JsonReader.Token.STRING) reader.nextString() else {
                                reader.skipValue(); ""
                            }
                        }
                        "bypassServers" -> {
                            bypassServers = if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                                parseServerArray(reader, ServerKind.BYPASS)
                            } else {
                                reader.skipValue(); emptyList()
                            }
                        }
                        "proxyServers" -> {
                            proxyServers = if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                                parseServerArray(reader, ServerKind.PROXY)
                            } else {
                                reader.skipValue(); emptyList()
                            }
                        }
                        "proxySources" -> {
                            proxySources = if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                                parseProxySources(reader)
                            } else {
                                reader.skipValue(); emptyList()
                            }
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
            }

            val bypassKeySet = bypassServers.map { it.addressPortKey.lowercase(Locale.ROOT) }.toSet()
            val isolatedProxyServers = proxyServers.filterNot {
                it.addressPortKey.lowercase(Locale.ROOT) in bypassKeySet
            }

            RemoteServerCatalogData(
                schemaVersion = schemaVersion,
                updatedAt = updatedAt,
                bypassServers = bypassServers,
                proxyServers = isolatedProxyServers,
                proxySources = proxySources.ifEmpty { DEFAULT_PROXY_SOURCES },
                sourceLabel = sourceLabel
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun readStringOrEmpty(reader: JsonReader): String {
        return when (reader.peek()) {
            JsonReader.Token.STRING -> reader.nextString()
            JsonReader.Token.NUMBER -> reader.nextString()
            else -> {
                reader.skipValue()
                ""
            }
        }
    }

    private fun readIntOrDefault(reader: JsonReader, defaultValue: Int): Int {
        return when (reader.peek()) {
            JsonReader.Token.NUMBER -> runCatching { reader.nextInt() }.getOrDefault(defaultValue)
            JsonReader.Token.STRING -> reader.nextString().trim().toIntOrNull() ?: defaultValue
            else -> {
                reader.skipValue()
                defaultValue
            }
        }
    }

    private fun parseServerArray(reader: JsonReader, forcedKind: ServerKind): List<ServerLocation> {
        val result = ArrayList<ServerLocation>()
        val seenKeys = HashSet<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var rawId = ""
            var rawName = ""
            var rawFlag = ""
            var rawIp = ""
            var port = if (forcedKind == ServerKind.BYPASS) 443 else 8080
            var rawProto = "http"
            var rawCountry = ""
            var rawAzure = ""
            var rawDesc = ""

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id" -> rawId = readStringOrEmpty(reader)
                    "name" -> rawName = readStringOrEmpty(reader)
                    "flag" -> rawFlag = readStringOrEmpty(reader)
                    "ip" -> rawIp = readStringOrEmpty(reader)
                    "port" -> port = readIntOrDefault(reader, port)
                    "protocol" -> rawProto = readStringOrEmpty(reader)
                    "countryCode" -> rawCountry = readStringOrEmpty(reader)
                    "azureEndpoint" -> rawAzure = readStringOrEmpty(reader)
                    "description" -> rawDesc = readStringOrEmpty(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            val ip = rawIp.trim()
            if (!LiveProxyFetcher.isValidPublicEndpoint(ip, port)) continue

            val cc = rawCountry.trim().uppercase(Locale.ROOT)
            if (cc.isBlank() || !GeoIpDetector.SUPPORTED_COUNTRIES.contains(cc)) continue

            val key = "${ip.lowercase(Locale.ROOT)}:$port"
            if (!seenKeys.add(key)) continue

            val normalizedProto = if (rawProto.trim().lowercase(Locale.ROOT) == "socks5") "socks5" else "http"
            val idPrefix = if (forcedKind == ServerKind.PROXY) "gh_proxy_" else "gh_bypass_"
            val id = rawId.trim().ifBlank {
                "${idPrefix}${cc.lowercase(Locale.ROOT)}_${ip.replace('.', '_')}_$port"
            }
            val flag = rawFlag.trim().ifBlank { GeoIpDetector.getFlagEmoji(cc) }
            val name = rawName.trim().ifBlank { "$flag $cc • $ip" }
            val azureEndpoint = rawAzure.trim().ifBlank {
                GeoIpDetector.getAzureEndpointForCountry(cc)
            }
            val description = rawDesc.trim().ifBlank {
                if (forcedKind == ServerKind.PROXY) "Proxy • ${normalizedProto.uppercase(Locale.ROOT)}" else cc
            }

            result.add(
                ServerLocation(
                    id = id,
                    name = name,
                    flag = flag,
                    ip = ip,
                    port = port,
                    protocol = normalizedProto,
                    azureEndpoint = azureEndpoint,
                    description = description,
                    speedMbps = 0,
                    countryCode = cc,
                    isCustom = false,
                    isVerified = forcedKind == ServerKind.BYPASS,
                    kind = forcedKind,
                    safetyBadge = if (forcedKind == ServerKind.PROXY) "GitHub Proxy" else "Bypass"
                )
            )
        }
        reader.endArray()
        return result
    }

    private fun parseProxySources(reader: JsonReader): List<ProxyFeedSource> {
        val list = mutableListOf<ProxyFeedSource>()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var id = ""
            var type = "plain_ip_port"
            var proto = "http"
            var urlTemplate = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id" -> id = readStringOrEmpty(reader).trim()
                    "type" -> type = readStringOrEmpty(reader).trim().lowercase(Locale.ROOT)
                    "protocol" -> proto = readStringOrEmpty(reader).trim().lowercase(Locale.ROOT)
                    "urlTemplate" -> urlTemplate = readStringOrEmpty(reader).trim()
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            // Chỉ chấp nhận nguồn HTTPS hợp lệ
            if (id.isBlank() || !urlTemplate.startsWith("https://")) continue
            if (type != "plain_ip_port" &&
                type != "geonode_json" &&
                type != "proxyscrape_v4_json" &&
                type != "proxifly_json"
            ) {
                continue
            }
            list.add(ProxyFeedSource(id = id, type = type, protocol = proto, urlTemplate = urlTemplate))
        }
        reader.endArray()
        return list
    }

    fun loadCachedCatalog(context: Context): Pair<RemoteServerCatalogData, Long>? {
        return try {
            val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = sp.getString(KEY_REMOTE_CATALOG_JSON, null) ?: return null
            val source = sp.getString(KEY_REMOTE_CATALOG_SOURCE, "Cache") ?: "Cache"
            val syncedAt = sp.getLong(KEY_REMOTE_CATALOG_SYNCED_AT, 0L)
            val parsed = parseCatalogJson(raw, sourceLabel = source) ?: return null
            parsed to syncedAt
        } catch (_: Exception) {
            null
        }
    }

    fun saveCachedCatalog(context: Context, rawJson: String, sourceLabel: String) {
        try {
            val incoming = parseCatalogJson(rawJson, sourceLabel = sourceLabel)
            if (incoming == null || incoming.bypassServers.isEmpty()) {
                com.example.data.AppLogger.warn(
                    LOG_TAG_SERVER_CATALOG,
                    "Blocked saving invalid/empty catalog cache from '$sourceLabel'"
                )
                return
            }
            val existing = loadCachedCatalog(context)?.first
            if (existing != null && shouldKeepExistingOverIncoming(
                    existingUpdatedAtIso = existing.updatedAt,
                    incomingUpdatedAtIso = incoming.updatedAt,
                    existingCount = existing.bypassServers.size,
                    incomingCount = incoming.bypassServers.size
                )
            ) {
                com.example.data.AppLogger.warn(
                    LOG_TAG_SERVER_CATALOG,
                    "Blocked cache rollback from '$sourceLabel': incoming updatedAt=${incoming.updatedAt.ifBlank { "none" }} (${incoming.bypassServers.size}) < cached updatedAt=${existing.updatedAt.ifBlank { "none" }} (${existing.bypassServers.size})"
                )
                return
            }
            val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            sp.edit()
                .putString(KEY_REMOTE_CATALOG_JSON, rawJson)
                .putString(KEY_REMOTE_CATALOG_SOURCE, sourceLabel)
                .putLong(KEY_REMOTE_CATALOG_SYNCED_AT, System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
        }
    }
}
