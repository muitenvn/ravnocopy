package com.example.cloudplay

import android.util.Log
import android.webkit.JavascriptInterface
import com.example.vpn.VpnManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.lang.ref.WeakReference

data class TranslationInfo(
    val isEnabled: Boolean = true,
    val translatedCount: Int = 0
)

data class HardwareCodecSupport(
    val hwH264Baseline: Boolean = true,
    val hwH264Main: Boolean = true,
    val hwH264High: Boolean = true,
    val hwVp9: Boolean = false,
    val hwAv1: Boolean = false
)

class XboxBridge(
    private val controller: StreamController,
    private var webViewRef: WeakReference<android.webkit.WebView>? = null
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    @Volatile
    private var currentNavigatedUrl: String? = null

    @Volatile
    private var exitPreviewSignalListener: ((String) -> Unit)? = null

    fun setWebView(webView: android.webkit.WebView) {
        webViewRef = WeakReference(webView)
    }

    fun setExitPreviewSignalListener(listener: ((String) -> Unit)?) {
        exitPreviewSignalListener = listener
    }

    fun updateCurrentUrl(url: String?) {
        if (!url.isNullOrBlank()) {
            currentNavigatedUrl = url
        }
    }

    /**
     * Cancels the CoroutineScope and clears WebView reference when WebView or Activity is destroyed.
     */
    fun release() {
        exitPreviewSignalListener = null
        webViewRef?.clear()
        webViewRef = null
        scope.cancel()
    }

    fun cancel() {
        release()
    }

    companion object {
        private const val TAG = "XboxBridge"
        private val _translationInfo = MutableStateFlow(TranslationInfo())
        val translationInfo: StateFlow<TranslationInfo> = _translationInfo.asStateFlow()

        private val _nativeGyroSupported = MutableStateFlow(false)
        val nativeGyroSupported: StateFlow<Boolean> = _nativeGyroSupported.asStateFlow()

        fun resetNativeGyroSupport() {
            _nativeGyroSupported.value = false
        }

        val TRUSTED_DOMAINS = listOf(
            "xbox.com",
            "xboxlive.com",
            "xboxservices.com",
            "live.com",
            "live.net",
            "microsoft.com",
            "microsoftonline.com",
            "msauth.net"
        )

        fun isTrustedDomainHost(host: String?): Boolean {
            if (host.isNullOrBlank()) return false
            val cleanHost = host.lowercase()
            return TRUSTED_DOMAINS.any { domain -> cleanHost == domain || cleanHost.endsWith(".$domain") }
        }

        fun isXboxHost(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val parsedScheme: String? = try {
                android.net.Uri.parse(url)?.scheme?.lowercase()
            } catch (_: Exception) {
                null
            } ?: try {
                java.net.URI(url).scheme?.lowercase()
            } catch (_: Exception) {
                null
            }
            if (parsedScheme != "https") return false

            val host: String = try {
                android.net.Uri.parse(url)?.host?.lowercase()
            } catch (_: Exception) {
                null
            } ?: try {
                java.net.URI(url).host?.lowercase()
            } catch (_: Exception) {
                null
            } ?: return false

            return host == "xbox.com" || host.endsWith(".xbox.com")
        }

        fun isTrustedHost(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val parsedScheme: String? = try {
                android.net.Uri.parse(url)?.scheme?.lowercase()
            } catch (_: Exception) {
                null
            } ?: try {
                java.net.URI(url).scheme?.lowercase()
            } catch (_: Exception) {
                null
            }
            if (parsedScheme != "https") return false

            val host: String = try {
                android.net.Uri.parse(url)?.host?.lowercase()
            } catch (_: Exception) {
                null
            } ?: try {
                java.net.URI(url).host?.lowercase()
            } catch (_: Exception) {
                null
            } ?: return false

            return isTrustedDomainHost(host)
        }

        @Volatile
        private var cachedHardwareCodecSupport: HardwareCodecSupport? = null

        @Volatile
        private var lastInjectionCacheKey: String? = null

        @Volatile
        private var lastInjectionScript: String? = null

        fun queryHardwareCodecSupport(): HardwareCodecSupport {
            cachedHardwareCodecSupport?.let { return it }
            var h264Any = false
            var h264Baseline = false
            var h264Main = false
            var h264High = false
            var vp9 = false
            var av1 = false
            try {
                val codecList = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                for (info in codecList.codecInfos) {
                    if (info.isEncoder) continue
                    val nameLower = info.name.lowercase()
                    val isSoftware = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        info.isSoftwareOnly
                    } else {
                        nameLower.startsWith("omx.google.") ||
                            nameLower.startsWith("c2.android.") ||
                            nameLower.contains(".sw.") ||
                            nameLower.contains("ffmpeg")
                    }
                    if (isSoftware) continue

                    for (type in info.supportedTypes) {
                        when (type.lowercase()) {
                            android.media.MediaFormat.MIMETYPE_VIDEO_AVC.lowercase(), "video/avc" -> {
                                h264Any = true
                                try {
                                    val caps = info.getCapabilitiesForType(type)
                                    val profileLevels = caps?.profileLevels
                                    if (profileLevels != null && profileLevels.isNotEmpty()) {
                                        for (pl in profileLevels) {
                                            when (pl.profile) {
                                                android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
                                                android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline -> h264Baseline = true
                                                android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileMain -> h264Main = true
                                                android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                                                android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedHigh,
                                                android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 -> h264High = true
                                            }
                                        }
                                    } else {
                                        h264Baseline = true
                                        h264Main = true
                                        h264High = true
                                    }
                                } catch (_: Exception) {
                                    h264Baseline = true
                                    h264Main = true
                                    h264High = true
                                }
                            }
                            android.media.MediaFormat.MIMETYPE_VIDEO_VP9.lowercase(), "video/x-vnd.on2.vp9" -> {
                                vp9 = true
                            }
                            android.media.MediaFormat.MIMETYPE_VIDEO_AV1.lowercase(), "video/av01" -> {
                                av1 = true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                h264Any = true
                h264Baseline = true
                h264Main = true
                h264High = true
            }
            if (h264Any && !h264Baseline && !h264Main && !h264High) {
                h264Baseline = true
                h264Main = true
                h264High = true
            }
            val result = HardwareCodecSupport(
                hwH264Baseline = h264Baseline,
                hwH264Main = h264Main,
                hwH264High = h264High,
                hwVp9 = vp9,
                hwAv1 = av1
            )
            cachedHardwareCodecSupport = result
            return result
        }

        fun shouldUseDesktopUserAgentForStream(
            forceDesktopUserAgent: Boolean,
            lowEndDeviceMode: Boolean,
            cellularMode: com.example.data.CellularOptimizationMode,
            isCellular: Boolean,
            isWeakWifiSignal: Boolean,
            decodeRelief720p: Boolean
        ): Boolean {
            if (!forceDesktopUserAgent || lowEndDeviceMode) return false
            return when (cellularMode) {
                com.example.data.CellularOptimizationMode.DATA_SAVER_HIGH_SPEED -> false
                com.example.data.CellularOptimizationMode.HIGH,
                com.example.data.CellularOptimizationMode.MAX_SPEED_UNCAPPED -> true
                com.example.data.CellularOptimizationMode.MEDIUM -> !isCellular && !decodeRelief720p
                com.example.data.CellularOptimizationMode.AUTO -> !isCellular && !isWeakWifiSignal && !decodeRelief720p
            }
        }

        fun shouldPreferLowLatencyH264(
            lowEndDeviceMode: Boolean,
            cellularMode: com.example.data.CellularOptimizationMode,
            isCellular: Boolean,
            isWeakWifiSignal: Boolean,
            decodeRelief720p: Boolean
        ): Boolean {
            if (lowEndDeviceMode || isCellular || isWeakWifiSignal || decodeRelief720p) return true
            return when (cellularMode) {
                com.example.data.CellularOptimizationMode.DATA_SAVER_HIGH_SPEED,
                com.example.data.CellularOptimizationMode.MEDIUM,
                com.example.data.CellularOptimizationMode.AUTO -> true
                com.example.data.CellularOptimizationMode.HIGH,
                com.example.data.CellularOptimizationMode.MAX_SPEED_UNCAPPED -> false
            }
        }

        /**
         * Thuần Kotlin tham chiếu để kiểm thử đơn vị và khớp 1:1 với logic giới hạn bitrate SDP trong WebView.
         */
        fun clampSdpVideoBitrateKbps(rawSdp: String, targetKbps: Int): String {
            val safeKbps = targetKbps.coerceIn(1500, 25000)
            val videoIdx = rawSdp.indexOf("m=video ")
            if (videoIdx == -1) return rawSdp
            val beforeVideo = rawSdp.substring(0, videoIdx)
            val fromVideo = rawSdp.substring(videoIdx)
            val nextMediaMatch = Regex("\r?\nm=").find(fromVideo, startIndex = 8)
            var videoSection = if (nextMediaMatch != null) fromVideo.substring(0, nextMediaMatch.range.first) else fromVideo
            val afterVideo = if (nextMediaMatch != null) fromVideo.substring(nextMediaMatch.range.first) else ""

            val asRegex = Regex("(?m)^b=AS:(\\d+)(\r?)$")
            val tiasRegex = Regex("(?m)^b=TIAS:(\\d+)(\r?)$")
            val hasAs = asRegex.containsMatchIn(videoSection)
            val hasTias = tiasRegex.containsMatchIn(videoSection)

            if (hasAs) {
                videoSection = asRegex.replace(videoSection) { m ->
                    val existing = m.groupValues[1].toIntOrNull() ?: safeKbps
                    "b=AS:${minOf(existing, safeKbps)}${m.groupValues[2]}"
                }
            }
            if (hasTias) {
                val targetBps = safeKbps * 1000
                videoSection = tiasRegex.replace(videoSection) { m ->
                    val existing = m.groupValues[1].toIntOrNull() ?: targetBps
                    "b=TIAS:${minOf(existing, targetBps)}${m.groupValues[2]}"
                }
            }
            if (!hasAs && !hasTias) {
                val cInRegex = Regex("(c=IN [^\r\n]+\r?\n)")
                videoSection = if (cInRegex.containsMatchIn(videoSection)) {
                    cInRegex.replaceFirst(videoSection, "$1b=AS:$safeKbps\r\n")
                } else {
                    Regex("(m=video [^\r\n]+\r?\n)").replaceFirst(videoSection, "$1b=AS:$safeKbps\r\n")
                }
            }
            return beforeVideo + videoSection + afterVideo
        }

        fun getInjectionScript(
            clarityBoost: Boolean,
            clarityPreset: String = "BALANCED",
            maxBitrateMbps: Int = 15,
            antiAfk: Boolean = true,
            targetCountry: String = "JP",
            targetIp: String = "138.199.21.239",
            userLocale: String = "en-US",
            xcloudTranslate: Boolean = true,
            preserveTitles: Boolean = true,
            bilingualMode: Boolean = false,
            hideStreamStats: Boolean = true,
            cellularMode: String = "saver",
            networkTuningMode: String = "auto",
            speedFirstPriority: Boolean = true,
            effectiveBitrateMbps: Int = 8,
            lowEndDeviceMode: Boolean = false,
            virtualGamepadEnabled: Boolean = false,
            renderScaleFactor: Float = 1.0f,
            fpsCap: Int = 60,
            gpuLoadReduction: Boolean = true,
            isCellular: Boolean = false,
            targetAzureEndpoint: String = "",
            bypassEnabled: Boolean = true,
            autoExitPreviewAllowed: Boolean = true,
            preferLowLatencyDecode: Boolean = true
        ): String {
            val currentConfig = com.example.data.SettingsRepository.config.value
            val isEnglishUi = currentConfig.isEnglishUI()
            val autoExitPreviewEnabled = autoExitPreviewAllowed &&
                currentConfig.autoExitPreviewHandlerEnabled &&
                currentConfig.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC
            val nativeGyroAllowed = currentConfig.gyroEnabled &&
                currentConfig.gyroMode == com.example.data.GyroControlMode.GAME_NATIVE
            val targetTranslateLang = currentConfig.getTargetTranslateLanguageCode()
            val safeTargetCountry = targetCountry.trim().uppercase()
            val safeTargetIp = if (bypassEnabled) targetIp.trim() else ""
            val safeAzureEndpoint = targetAzureEndpoint.trim()
            val cacheKey = "$clarityBoost|$clarityPreset|$maxBitrateMbps|$antiAfk|$safeTargetCountry|$safeTargetIp|$safeAzureEndpoint|$bypassEnabled|$userLocale|$xcloudTranslate|$preserveTitles|$bilingualMode|$hideStreamStats|$cellularMode|$networkTuningMode|$speedFirstPriority|$effectiveBitrateMbps|$lowEndDeviceMode|$virtualGamepadEnabled|$renderScaleFactor|$fpsCap|$gpuLoadReduction|$isCellular|$preferLowLatencyDecode|$isEnglishUi|$autoExitPreviewEnabled|$nativeGyroAllowed|$targetTranslateLang|${currentConfig.hashCode()}"
            if (cacheKey == lastInjectionCacheKey) {
                lastInjectionScript?.let { return it }
            }
            val hwCaps = queryHardwareCodecSupport()
            val translatorScript = XboxTranslator.getTranslatorScript(
                enabled = xcloudTranslate,
                preserveGameTitles = preserveTitles,
                bilingualMode = bilingualMode,
                hideStreamStats = hideStreamStats,
                targetLanguage = targetTranslateLang
            )
            val initPhysConfJson = runCatching {
                val physMapJson = org.json.JSONObject().apply {
                    com.example.data.SettingsRepository.parsePhysicalButtonMap(currentConfig.physicalGamepadButtonMap).forEach { (k, v) ->
                        put(k.toString(), v)
                    }
                }.toString()
                org.json.JSONObject().apply {
                    put("buttonMap", org.json.JSONObject(physMapJson))
                    put("leftInner", currentConfig.physLeftStickInnerDeadzone.toDouble())
                    put("leftOuter", currentConfig.physLeftStickOuterDeadzone.toDouble())
                    put("rightInner", currentConfig.physRightStickInnerDeadzone.toDouble())
                    put("rightOuter", currentConfig.physRightStickOuterDeadzone.toDouble())
                    put("shortcutsEnabled", currentConfig.controllerShortcutsEnabled)
                    put("shortcutStatsBtn", currentConfig.shortcutToggleStatsButton)
                    put("shortcutVpadBtn", currentConfig.shortcutToggleVirtualPadButton)
                    put("shortcutRecBtn", currentConfig.shortcutToggleRecordingButton)
                }.toString()
            }.getOrDefault("{}")
            return """
                (function() {
                    window.__cloudPlayIsEnglishUi = $isEnglishUi;
                    if (window.__cloudPlayInjected) {
                        if (window.__updateRegionAndLocale) window.__updateRegionAndLocale({ country: "$safeTargetCountry", ip: "$safeTargetIp", azureEndpoint: "$safeAzureEndpoint", bypassEnabled: $bypassEnabled, locale: "$userLocale" });
                        if (window.__setClarityPreset) window.__setClarityPreset($clarityBoost ? "$clarityPreset" : "OFF");
                        if (window.__toggleClarityBoost) window.__toggleClarityBoost($clarityBoost);
                        if (window.__toggleXCloudTranslation) window.__toggleXCloudTranslation($xcloudTranslate);
                        if (window.__setXCloudTranslationConfig) window.__setXCloudTranslationConfig({ preserveTitles: $preserveTitles, bilingual: $bilingualMode, hideStats: $hideStreamStats });
                        if (window.__toggleStreamStatsOverlay) window.__toggleStreamStatsOverlay($hideStreamStats);
                        if (window.__updateNetworkProfile) window.__updateNetworkProfile({ cellularMode: "$cellularMode", networkTuningMode: "$networkTuningMode", speedFirst: $speedFirstPriority, targetBitrate: $effectiveBitrateMbps, lowEndDeviceMode: $lowEndDeviceMode, isCellular: $isCellular, preferLowLatencyDecode: $preferLowLatencyDecode });
                        if (window.__updateGraphicsTuning) window.__updateGraphicsTuning({ renderScale: $renderScaleFactor, fpsCap: $fpsCap, gpuLoadReduction: $gpuLoadReduction, lowEndDeviceMode: $lowEndDeviceMode });
                        if (window.__setVirtualGamepadEnabled) window.__setVirtualGamepadEnabled($virtualGamepadEnabled);
                        if (window.__setAutoExitPreviewEnabled) window.__setAutoExitPreviewEnabled($autoExitPreviewEnabled);
                        if (window.__setNativeGyroAllowed) window.__setNativeGyroAllowed($nativeGyroAllowed);
                        if (window.__updatePhysicalControllerConfig) window.__updatePhysicalControllerConfig($initPhysConfJson);
                        if ($lowEndDeviceMode && window.__pauseTranslator) window.__pauseTranslator();
                        return;
                    }
                    window.__cloudPlayInjected = true;
                    window.__virtualGamepadEnabled = $virtualGamepadEnabled;
                    window.__autoExitPreviewEnabled = $autoExitPreviewEnabled;
                    window.__setAutoExitPreviewEnabled = function(enabled) {
                        window.__autoExitPreviewEnabled = !!enabled;
                        if (!enabled) {
                            window.__cpExitPreviewStage = 'IDLE';
                        }
                    };
                    window.__cpNativeGyroAllowed = $nativeGyroAllowed;
                    (function installNativeGyroMonitor() {
                        if (window.__cpNativeGyroMonitorInstalled) return;
                        window.__cpNativeGyroMonitorInstalled = true;
                        const motionTypes = {
                            deviceorientation: true,
                            deviceorientationabsolute: true,
                            devicemotion: true
                        };
                        const entries = [];
                        let lastReported = null;

                        function hasActiveNativeMotion() {
                            return entries.length > 0 ||
                                typeof window.ondeviceorientation === 'function' ||
                                typeof window.ondevicemotion === 'function';
                        }

                        function reportNativeGyroState(force) {
                            const active = hasActiveNativeMotion();
                            if (force || active !== lastReported) {
                                lastReported = active;
                                try {
                                    if (window.CloudPlayBridge && typeof window.CloudPlayBridge.onNativeGyroSupportChanged === 'function') {
                                        window.CloudPlayBridge.onNativeGyroSupportChanged(active);
                                    }
                                } catch (e) {}
                            }
                        }

                        function removeEntry(target) {
                            const idx = entries.indexOf(target);
                            if (idx >= 0) {
                                entries.splice(idx, 1);
                                reportNativeGyroState(false);
                            }
                        }

                        const origAdd = window.addEventListener;
                        const origRemove = window.removeEventListener;
                        if (typeof origAdd === 'function' && typeof origRemove === 'function') {
                            window.addEventListener = function(type, listener, options) {
                                const t = typeof type === 'string' ? type.toLowerCase() : '';
                                const validListener = typeof listener === 'function' || (listener && typeof listener.handleEvent === 'function');
                                if (!motionTypes[t] || !validListener) {
                                    return origAdd.apply(this, arguments);
                                }
                                const capture = typeof options === 'boolean' ? options : !!(options && options.capture);
                                for (let i = 0; i < entries.length; i++) {
                                    const e = entries[i];
                                    if (e.type === t && e.listener === listener && e.capture === capture) {
                                        return;
                                    }
                                }
                                const isOnce = typeof options === 'object' && options !== null && !!options.once;
                                const entry = { type: t, listener: listener, capture: capture, wrapper: null };
                                const wrapper = function(ev) {
                                    if (!window.__cpNativeGyroAllowed) return;
                                    if (isOnce) {
                                        removeEntry(entry);
                                        try { origRemove.call(window, type, wrapper, capture); } catch (e) {}
                                    }
                                    if (typeof listener === 'function') {
                                        return listener.call(this, ev);
                                    }
                                    return listener.handleEvent(ev);
                                };
                                entry.wrapper = wrapper;
                                entries.push(entry);
                                let passOpts = options;
                                if (isOnce && typeof options === 'object' && options !== null) {
                                    passOpts = { capture: capture, passive: !!options.passive };
                                    if (options.signal) passOpts.signal = options.signal;
                                }
                                if (typeof options === 'object' && options !== null && options.signal && typeof options.signal.addEventListener === 'function') {
                                    try {
                                        options.signal.addEventListener('abort', function() { removeEntry(entry); }, { once: true });
                                    } catch (e) {}
                                }
                                reportNativeGyroState(false);
                                return origAdd.call(this, type, wrapper, passOpts);
                            };

                            window.removeEventListener = function(type, listener, options) {
                                const t = typeof type === 'string' ? type.toLowerCase() : '';
                                if (!motionTypes[t]) {
                                    return origRemove.apply(this, arguments);
                                }
                                const capture = typeof options === 'boolean' ? options : !!(options && options.capture);
                                for (let i = 0; i < entries.length; i++) {
                                    const e = entries[i];
                                    if (e.type === t && e.listener === listener && e.capture === capture) {
                                        entries.splice(i, 1);
                                        reportNativeGyroState(false);
                                        return origRemove.call(this, type, e.wrapper, options);
                                    }
                                }
                                return origRemove.apply(this, arguments);
                            };
                        }

                        window.__setNativeGyroAllowed = function(allowed) {
                            window.__cpNativeGyroAllowed = !!allowed;
                            reportNativeGyroState(true);
                        };
                        reportNativeGyroState(true);
                    })();
                    window.__isRecordingPerformanceMode = false;
                    window.__physControllerConfig = $initPhysConfJson;
                    window.__updatePhysicalControllerConfig = function(conf) {
                        if (!conf) return;
                        const norm = Object.assign({}, conf);
                        if (norm.remap && !norm.buttonMap) norm.buttonMap = norm.remap;
                        if (typeof norm.lInner === 'number' && typeof norm.leftInner !== 'number') norm.leftInner = norm.lInner;
                        if (typeof norm.lOuter === 'number' && typeof norm.leftOuter !== 'number') norm.leftOuter = norm.lOuter;
                        if (typeof norm.rInner === 'number' && typeof norm.rightInner !== 'number') norm.rightInner = norm.rInner;
                        if (typeof norm.rOuter === 'number' && typeof norm.rightOuter !== 'number') norm.rightOuter = norm.rOuter;
                        if (typeof norm.shortcutStats === 'number' && typeof norm.shortcutStatsBtn !== 'number') norm.shortcutStatsBtn = norm.shortcutStats;
                        if (typeof norm.shortcutVirtualPad === 'number' && typeof norm.shortcutVpadBtn !== 'number') norm.shortcutVpadBtn = norm.shortcutVirtualPad;
                        if (typeof norm.shortcutRecord === 'number' && typeof norm.shortcutRecBtn !== 'number') norm.shortcutRecBtn = norm.shortcutRecord;
                        window.__physControllerConfig = Object.assign(window.__physControllerConfig || {}, norm);
                    };

                    window.__cpExitPreviewStage = window.__cpExitPreviewStage || 'IDLE';
                    window.__cpExitPreviewInFlightFetches = 0;
                    window.__cpExitPreviewCompletedFetches = 0;
                    window.__cpExitPreviewLastFetchDoneAt = 0;
                    window.__cpExitPreviewObserveUntil = 0;
                    window.__cpExitPreviewNetLogCount = 0;
                    window.__cpExitPreviewNavToClassic = false;
                    window.__cpLastManualExitEmitAt = 0;

                    window.__cpEmitExitPreviewNet = function(rawUrl, statusCode) {
                        try {
                            if ((window.__cpExitPreviewNetLogCount || 0) >= 25) return;
                            const u = new URL(String(rawUrl || ''), location.href);
                            const p = (u.pathname || '/').toLowerCase();
                            if (p.endsWith('.png') || p.endsWith('.jpg') || p.endsWith('.jpeg') || p.endsWith('.webp') ||
                                p.endsWith('.svg') || p.endsWith('.gif') || p.endsWith('.ico') ||
                                p.endsWith('.woff') || p.endsWith('.woff2') || p.endsWith('.ttf') ||
                                p.endsWith('.css') || p.endsWith('.js')) {
                                return;
                            }
                            window.__cpExitPreviewNetLogCount = (window.__cpExitPreviewNetLogCount || 0) + 1;
                            let safeHostPath = (u.host || '') + (u.pathname || '/');
                            try {
                                const qKeys = [];
                                u.searchParams.forEach(function(_v, k) {
                                    const cleanK = String(k || '').replace(/[^a-zA-Z0-9_.-]/g, '');
                                    if (cleanK && qKeys.indexOf(cleanK) === -1 && qKeys.length < 10) qKeys.push(cleanK);
                                });
                                if (qKeys.length > 0) {
                                    qKeys.sort();
                                    safeHostPath += '?qkeys=' + qKeys.join(',');
                                }
                            } catch (qErr) {}
                            const st = (statusCode === undefined || statusCode === null) ? 'ERR' : String(statusCode);
                            notify('onRegionUnlockSignal', 'EXIT_PREVIEW_NET|' + safeHostPath + '|' + st);
                        } catch (e) {}
                    };

                    window.__cpEmitExitPreviewCkMeta = function(phaseTag) {
                        try {
                            if (!window.cookieStore || typeof window.cookieStore.getAll !== 'function') return;
                            window.cookieStore.getAll().then(function(list) {
                                try {
                                    if (!Array.isArray(list)) return;
                                    const out = [];
                                    for (let i = 0; i < list.length && out.length < 40; i++) {
                                        const c = list[i];
                                        if (!c || !c.name) continue;
                                        const nm = String(c.name).replace(/[|;,=\s]/g, '');
                                        if (!nm) continue;
                                        const dom = String(c.domain || location.hostname || '').replace(/[|;,=\s]/g, '');
                                        const path = String(c.path || '/').replace(/[|;,=\s]/g, '');
                                        const hasExp = (c.expires !== null && c.expires !== undefined) ? '1' : '0';
                                        out.push(nm + '@' + dom + '^' + path + '^' + hasExp);
                                    }
                                    notify('onRegionUnlockSignal', 'EXIT_PREVIEW_CKMETA|' + phaseTag + '|' + out.join(';'));
                                } catch (e2) {}
                            }).catch(function() {});
                        } catch (e) {}
                    };

                    function isFortniteSession() {
                        const h = (location.href || '').toLowerCase();
                        return h.indexOf('fortnite') !== -1 || h.indexOf('bt5p2x999vh2') !== -1 || !!window.__fortniteArenaMode;
                    }
                    window.__isFortniteSession = isFortniteSession;

                    window.__networkProfile = {
                        cellularMode: "$cellularMode",
                        networkTuningMode: "$networkTuningMode",
                        speedFirst: $speedFirstPriority,
                        targetBitrate: $effectiveBitrateMbps,
                        lowEndDeviceMode: $lowEndDeviceMode,
                        isCellular: $isCellular,
                        preferLowLatencyDecode: $preferLowLatencyDecode
                    };

                    window.__graphicsTuning = {
                        renderScale: $renderScaleFactor,
                        fpsCap: $fpsCap,
                        gpuLoadReduction: $gpuLoadReduction,
                        lowEndDeviceMode: $lowEndDeviceMode
                    };

                    window.__updateNetworkProfile = function(conf) {
                        if (!conf) return;
                        window.__networkProfile = Object.assign(window.__networkProfile || {}, conf);
                        if (window.__networkProfile.lowEndDeviceMode && window.__pauseTranslator) {
                            window.__pauseTranslator();
                        }
                        if (window.__applyGpuAndRenderScaleCss) window.__applyGpuAndRenderScaleCss();
                    };

                    let cachedStreamVideo = null;
                    function findActiveStreamVideo() {
                        if (cachedStreamVideo && cachedStreamVideo.isConnected && cachedStreamVideo.readyState >= 1) {
                            return cachedStreamVideo;
                        }
                        const v = document.querySelector('video#stream-video, video[data-testid="stream-video"], #segmented-video video, video');
                        if (v && v.isConnected) {
                            cachedStreamVideo = v;
                        }
                        return v;
                    }
                    window.__findActiveStreamVideo = findActiveStreamVideo;

                    function applyReceiverBufferTarget(receiver, kind, videoSec) {
                        if (!receiver) return;
                        try {
                            // CRITICAL FIX: Không ép playoutDelayHint hoặc jitterBufferTarget xuống 8ms-18ms (dưới 1 khung hình 16.67ms).
                            // Việc ép bộ đệm xuống dưới 1 frame làm cạn bộ đệm VCMTiming của Chromium, gây rớt khung hình liên tục,
                            // kích hoạt bão gói tin RTCP PLI / NACK khiến máy chủ Xbox lầm tưởng là lag mạng (hiện biểu tượng cảnh báo Ping)
                            // và gửi dồn dập IDR Keyframe khổng lồ làm thời gian giải mã (decodeTimeMs) tăng vọt.
                            // Đặt về null để bộ ước lượng Jitter tự nhiên của WebRTC (JitterEstimator + NetEq) tự cân bằng mượt mà.
                            if ('playoutDelayHint' in receiver && receiver.playoutDelayHint !== null) {
                                window.__cpDiagClearedHint = {
                                    kind: kind,
                                    prevPlayout: receiver.playoutDelayHint,
                                    prevTarget: ('jitterBufferTarget' in receiver) ? receiver.jitterBufferTarget : null,
                                    at: Date.now()
                                };
                                receiver.playoutDelayHint = null;
                            }
                            if ('jitterBufferTarget' in receiver && receiver.jitterBufferTarget !== null) {
                                if (!window.__cpDiagClearedHint || window.__cpDiagClearedHint.at !== Date.now()) {
                                    window.__cpDiagClearedHint = {
                                        kind: kind,
                                        prevPlayout: ('playoutDelayHint' in receiver) ? receiver.playoutDelayHint : null,
                                        prevTarget: receiver.jitterBufferTarget,
                                        at: Date.now()
                                    };
                                }
                                receiver.jitterBufferTarget = null;
                            }
                        } catch (e) {}
                    }

                    window.__setAdaptiveBitrate = function(targetMbps, smoothGlide) {
                        const mbps = Math.max(1.0, Math.min(20.0, parseFloat(targetMbps) || 10.0));
                        if (window.__networkProfile) {
                            window.__networkProfile.targetBitrate = mbps;
                        }
                        // Đảm bảo các receiver đang chạy được giải phóng khỏi mọi giới hạn bộ đệm nhân tạo trước đó
                        try {
                            const pc = window.__activePeerConnection;
                            if (pc && typeof pc.getReceivers === 'function') {
                                const receivers = pc.getReceivers();
                                for (let i = 0; i < receivers.length; i++) {
                                    const r = receivers[i];
                                    if (r && r.track && (r.track.kind === 'video' || r.track.kind === 'audio')) {
                                        applyReceiverBufferTarget(r, r.track.kind, null);
                                    }
                                }
                            }
                        } catch (e) {}
                    };

                    function notify(method, arg) {
                        try {
                            if (method === 'onStreamConnected') {
                                if (window.__pauseTranslator) window.__pauseTranslator();
                            } else if (method === 'onStreamDisconnected') {
                                const isLowEnd = !!(window.__networkProfile && window.__networkProfile.lowEndDeviceMode);
                                if (!isLowEnd && window.__resumeTranslator) window.__resumeTranslator();
                            }
                            if (window.CloudPlayBridge && window.CloudPlayBridge[method]) {
                                window.CloudPlayBridge[method](arg);
                            }
                        } catch(e) {
                            console.error("CloudPlayBridge notification error: " + e);
                        }
                    }

                    let targetCountry = "$safeTargetCountry";
                    let bypassIp = "$safeTargetIp";
                    let targetAzureEndpoint = "$safeAzureEndpoint";
                    let bypassEnabled = $bypassEnabled;
                    let preferredLocale = "$userLocale";

                    const COUNTRY_REGION_PRIORITIES = {
                        JP: ['JAPANEAST', 'JAPANWEST'],
                        KR: ['KOREACENTRAL', 'KOREASOUTH'],
                        US: ['WESTUS2', 'WESTUS', 'CENTRALUS', 'EASTUS2', 'EASTUS', 'SOUTHCENTRALUS', 'NORTHCENTRALUS'],
                        CA: ['EASTUS2', 'WESTUS2', 'CENTRALUS', 'CANADACENTRAL'],
                        AU: ['AUSTRALIAEAST', 'AUSTRALIASOUTHEAST'],
                        NZ: ['AUSTRALIAEAST', 'AUSTRALIASOUTHEAST'],
                        GB: ['UKSOUTH', 'UKWEST', 'WESTEUROPE'],
                        IE: ['UKSOUTH', 'NORTHEUROPE', 'WESTEUROPE'],
                        DE: ['WESTEUROPE', 'GERMANYWESTCENTRAL', 'NORTHEUROPE'],
                        FR: ['WESTEUROPE', 'FRANCECENTRAL', 'UKSOUTH'],
                        NL: ['WESTEUROPE', 'NORTHEUROPE'],
                        BE: ['WESTEUROPE', 'UKSOUTH'],
                        AT: ['WESTEUROPE', 'SWITZERLANDNORTH'],
                        CH: ['WESTEUROPE', 'SWITZERLANDNORTH'],
                        ES: ['WESTEUROPE', 'UKSOUTH'],
                        PT: ['WESTEUROPE', 'UKSOUTH'],
                        IT: ['WESTEUROPE', 'SWITZERLANDNORTH'],
                        SE: ['NORTHEUROPE', 'SWEDENCENTRAL', 'WESTEUROPE'],
                        NO: ['NORTHEUROPE', 'WESTEUROPE'],
                        DK: ['NORTHEUROPE', 'WESTEUROPE'],
                        FI: ['NORTHEUROPE', 'SWEDENCENTRAL'],
                        PL: ['WESTEUROPE', 'NORTHEUROPE'],
                        CZ: ['WESTEUROPE', 'NORTHEUROPE'],
                        HU: ['WESTEUROPE', 'NORTHEUROPE'],
                        SK: ['WESTEUROPE', 'NORTHEUROPE'],
                        BR: ['BRAZILSOUTH', 'EASTUS2'],
                        MX: ['SOUTHCENTRALUS', 'WESTUS2', 'CENTRALUS'],
                        AR: ['BRAZILSOUTH'],
                        CL: ['BRAZILSOUTH'],
                        CO: ['EASTUS2', 'BRAZILSOUTH']
                    };

                    const COUNTRY_GEO_COORDS = {
                        JP: [35.6762, 139.6503],
                        KR: [37.5665, 126.9780],
                        US: [37.3382, -121.8863],
                        CA: [43.6532, -79.3832],
                        AU: [-33.8688, 151.2093],
                        NZ: [-36.8485, 174.7633],
                        GB: [51.5074, -0.1278],
                        IE: [53.3498, -6.2603],
                        DE: [50.1109, 8.6821],
                        FR: [48.8566, 2.3522],
                        NL: [52.3676, 4.9041],
                        BE: [50.8503, 4.3517],
                        AT: [48.2082, 16.3738],
                        CH: [47.3769, 8.5417],
                        ES: [40.4168, -3.7038],
                        PT: [38.7223, -9.1393],
                        IT: [45.4642, 9.1900],
                        SE: [59.3293, 18.0686],
                        NO: [59.9139, 10.7522],
                        DK: [55.6761, 12.5683],
                        FI: [60.1699, 24.9384],
                        PL: [52.2297, 21.0122],
                        CZ: [50.0755, 14.4378],
                        HU: [47.4979, 19.0402],
                        SK: [48.1486, 17.1077],
                        BR: [-23.5505, -46.6333],
                        MX: [19.4326, -99.1332],
                        AR: [-34.6037, -58.3816],
                        CL: [-33.4489, -70.6693],
                        CO: [4.7110, -74.0721]
                    };

                    function getDesiredRegions() {
                        const list = [];
                        if (targetAzureEndpoint) {
                            const prefix = String(targetAzureEndpoint).split('.')[0].replace(/[^a-zA-Z0-9]/g, '').toUpperCase();
                            if (prefix) list.push(prefix);
                        }
                        const cc = String(targetCountry || 'JP').toUpperCase();
                        const mapped = COUNTRY_REGION_PRIORITIES[cc] || ['JAPANEAST', 'KOREACENTRAL', 'WESTUS2'];
                        for (let i = 0; i < mapped.length; i++) {
                            if (list.indexOf(mapped[i]) === -1) list.push(mapped[i]);
                        }
                        return list;
                    }

                    function isActiveBypass() {
                        return !!(bypassEnabled && bypassIp && String(bypassIp).trim().length > 0);
                    }

                    function shouldInjectBypassHeader(url) {
                        if (!isActiveBypass() || !url) return false;
                        const lower = String(url).toLowerCase();
                        const isXboxBackend = lower.indexOf('xboxlive.com') !== -1 ||
                            lower.indexOf('xboxservices.com') !== -1 ||
                            lower.indexOf('xbox.com') !== -1;
                        if (!isXboxBackend) return false;
                        return lower.indexOf('/v2/login/user') !== -1 ||
                            lower.indexOf('/v2/login/device') !== -1 ||
                            lower.indexOf('/sessions/cloud/play') !== -1;
                    }

                    function isLoginOfferingUrl(url) {
                        if (!url) return false;
                        const lower = String(url).toLowerCase();
                        return lower.indexOf('/v2/login/user') !== -1 || lower.indexOf('/v2/login/device') !== -1;
                    }

                    function buildSpoofedHeaders(request, init) {
                        const merged = new Headers();
                        try {
                            if (request instanceof Request && request.headers) {
                                request.headers.forEach(function(val, key) {
                                    merged.set(key, val);
                                });
                            }
                            if (init && init.headers) {
                                const initHeaders = new Headers(init.headers);
                                initHeaders.forEach(function(val, key) {
                                    merged.set(key, val);
                                });
                            }
                            merged.set('X-Forwarded-For', bypassIp);
                        } catch (hdrErr) {}
                        return merged;
                    }

                    window.__updateRegionAndLocale = function(conf) {
                        if (!conf) return;
                        const prevIp = bypassIp;
                        if (typeof conf.bypassEnabled === 'boolean') bypassEnabled = conf.bypassEnabled;
                        if (conf.country) targetCountry = String(conf.country).trim().toUpperCase();
                        if (typeof conf.ip === 'string') bypassIp = conf.ip.trim();
                        if (typeof conf.azureEndpoint === 'string') targetAzureEndpoint = conf.azureEndpoint.trim();
                        if (prevIp !== bypassIp) {
                            try { regionCheckCountForUrl = 0; } catch (e) {}
                        }
                        if (conf.locale) {
                            preferredLocale = conf.locale;
                            try {
                                document.cookie = "MSPC-LOCALE=" + preferredLocale + ";domain=.xbox.com;path=/;max-age=31536000";
                            } catch(e) {}
                        }
                    };

                    // Set locale cookie to enforce user's selected language
                    try {
                        document.cookie = "MSPC-LOCALE=" + preferredLocale + ";domain=.xbox.com;path=/;max-age=31536000";
                    } catch(e) {}

                    // ==========================================
                    // 1. Smart Region Header Interceptor (CORS-safe, Headers-preserving)
                    // ==========================================
                    try {
                        const NATIVE_FETCH = window.fetch;
                        window.fetch = async function(request, init) {
                            const url = typeof request === 'string' ? request : String((request && (request.url || request.href)) || '');
                            const injectHeader = shouldInjectBypassHeader(url);
                            let fetchReq = request;
                            let fetchInit = init;

                            if (injectHeader) {
                                try {
                                    const mergedHeaders = buildSpoofedHeaders(request, init);
                                    if (request instanceof Request) {
                                        const clonedInit = Object.assign({}, init || {}, { headers: mergedHeaders });
                                        fetchReq = new Request(request, clonedInit);
                                        fetchInit = undefined;
                                    } else {
                                        fetchInit = Object.assign({}, init || {}, { headers: mergedHeaders });
                                    }
                                } catch (cloneErr) {
                                    fetchReq = request;
                                    fetchInit = init;
                                }
                            }

                            let response;
                            const trackExitFetch = (window.__cpExitPreviewStage === 'MODAL_OPENING' ||
                                window.__cpExitPreviewStage === 'OPTING_OUT' ||
                                (window.__cpExitPreviewObserveUntil && Date.now() < window.__cpExitPreviewObserveUntil));
                            if (trackExitFetch) {
                                window.__cpExitPreviewInFlightFetches = (window.__cpExitPreviewInFlightFetches || 0) + 1;
                            }
                            try {
                                response = await NATIVE_FETCH(fetchReq, fetchInit);
                            } catch(err) {
                                // Safe CORS fallback: if adding X-Forwarded-For caused a network/CORS rejection on non-login endpoints, retry cleanly once
                                if (injectHeader && !isLoginOfferingUrl(url)) {
                                    try {
                                        response = await NATIVE_FETCH(request, init);
                                    } catch (retryErr) {
                                        if (trackExitFetch) {
                                            window.__cpExitPreviewInFlightFetches = Math.max(0, (window.__cpExitPreviewInFlightFetches || 1) - 1);
                                            window.__cpExitPreviewCompletedFetches = (window.__cpExitPreviewCompletedFetches || 0) + 1;
                                            window.__cpExitPreviewLastFetchDoneAt = Date.now();
                                            if (window.__cpEmitExitPreviewNet) window.__cpEmitExitPreviewNet(url, 'ERR');
                                        }
                                        throw retryErr;
                                    }
                                } else {
                                    if (trackExitFetch) {
                                        window.__cpExitPreviewInFlightFetches = Math.max(0, (window.__cpExitPreviewInFlightFetches || 1) - 1);
                                        window.__cpExitPreviewCompletedFetches = (window.__cpExitPreviewCompletedFetches || 0) + 1;
                                        window.__cpExitPreviewLastFetchDoneAt = Date.now();
                                        if (window.__cpEmitExitPreviewNet) window.__cpEmitExitPreviewNet(url, 'ERR');
                                    }
                                    throw err;
                                }
                            }
                            if (trackExitFetch) {
                                window.__cpExitPreviewInFlightFetches = Math.max(0, (window.__cpExitPreviewInFlightFetches || 1) - 1);
                                window.__cpExitPreviewCompletedFetches = (window.__cpExitPreviewCompletedFetches || 0) + 1;
                                window.__cpExitPreviewLastFetchDoneAt = Date.now();
                                if (window.__cpEmitExitPreviewNet) window.__cpEmitExitPreviewNet(url, response ? response.status : 'NO_RES');
                            }

                            // Instant network-layer unlock detection on /v2/login/user
                            if (url.toLowerCase().indexOf('/v2/login/user') !== -1 && response) {
                                const pageHost = String(location.hostname || '').toLowerCase();
                                const uiHint = pageHost === 'play.xbox.com' ? 'NEW_UI' : 'CLASSIC';
                                let hasAuthHeader = false;
                                try {
                                    if (fetchReq instanceof Request && fetchReq.headers && fetchReq.headers.has('Authorization')) {
                                        hasAuthHeader = true;
                                    } else if (fetchInit && fetchInit.headers) {
                                        const h = new Headers(fetchInit.headers);
                                        hasAuthHeader = h.has('Authorization');
                                    }
                                } catch (authErr) {}
                                const authTag = hasAuthHeader ? 'AUTH=1' : 'AUTH=0';
                                if ((response.status === 403 || response.status === 451) && isActiveBypass()) {
                                    if (window.__lastUnlockSignal !== 'UNLOCK_FAIL') {
                                        window.__lastUnlockSignal = 'UNLOCK_FAIL';
                                        notify('onRegionUnlockSignal', 'UNLOCK_FAIL|LOGIN_HTTP_' + response.status + '|' + pageHost + '|' + uiHint + '|' + authTag);
                                    }
                                } else if (response.ok) {
                                    try {
                                        const clone = response.clone();
                                        const data = await clone.json();
                                        if (data) {
                                            const desiredRegions = getDesiredRegions();
                                            let matchedRegionName = desiredRegions[0] || 'JAPANEAST';
                                            let foundTargetRegion = false;

                                            if (data.offeringSettings && Array.isArray(data.offeringSettings.regions)) {
                                                const regions = data.offeringSettings.regions;
                                                data.offeringSettings.allowRegionSelection = true;
                                                if (regions.length === 0) {
                                                    if (isActiveBypass() && window.__lastUnlockSignal !== 'UNLOCK_FAIL') {
                                                        window.__lastUnlockSignal = 'UNLOCK_FAIL';
                                                        notify('onRegionUnlockSignal', 'UNLOCK_FAIL|LOGIN_EMPTY_REGIONS|' + pageHost + '|' + uiHint + '|' + authTag);
                                                    }
                                                } else {
                                                    let found = null;
                                                    if (isActiveBypass()) {
                                                        for (let p = 0; p < desiredRegions.length && !found; p++) {
                                                            const want = desiredRegions[p];
                                                            found = regions.find(function(r) {
                                                                if (!r) return false;
                                                                const rName = String(r.name || '').replace(/[^a-zA-Z0-9]/g, '').toUpperCase();
                                                                const rUri = String(r.baseUri || '').toLowerCase();
                                                                return rName === want || rUri.indexOf(want.toLowerCase()) !== -1;
                                                            });
                                                        }
                                                    }
                                                    if (!found) {
                                                        found = regions.find(function(r) { return r && r.isDefault; }) || regions[0];
                                                    }
                                                    if (found) {
                                                        found.isDefault = true;
                                                        regions.forEach(function(r) { if (r && r !== found) r.isDefault = false; });
                                                        matchedRegionName = String(found.name || matchedRegionName);
                                                        foundTargetRegion = true;
                                                    }
                                                }
                                            }

                                            if (foundTargetRegion) {
                                                window.__lastUnlockSignal = 'UNLOCK_OK';
                                                notify('onRegionUnlockSignal', 'UNLOCK_OK');
                                                if (isActiveBypass()) {
                                                    notify('onRegionBypassed', JSON.stringify({
                                                        country: targetCountry,
                                                        ip: bypassIp,
                                                        targetRegion: matchedRegionName
                                                    }));
                                                }
                                            }

                                            const modifiedBody = JSON.stringify(data);
                                            try {
                                                return new Response(modifiedBody, {
                                                    status: response.status,
                                                    statusText: response.statusText,
                                                    headers: response.headers
                                                });
                                            } catch (respErr) {
                                                Object.defineProperty(response, 'json', { value: () => Promise.resolve(data) });
                                                Object.defineProperty(response, 'text', { value: () => Promise.resolve(modifiedBody) });
                                            }
                                        }
                                    } catch(e) {
                                        // Ignore non-JSON login responses cleanly
                                    }
                                }
                            }

                            return response;
                        };

                        // Patch XMLHttpRequest cleanly (only X-Forwarded-For, no CORS-breaking extra headers)
                        const origXhrOpen = XMLHttpRequest.prototype.open;
                        const origXhrSend = XMLHttpRequest.prototype.send;
                        XMLHttpRequest.prototype.open = function(method, url) {
                            this._method = typeof method === 'string' ? method.toUpperCase() : 'GET';
                            this._url = typeof url === 'string' ? url : String((url && url.href) || url || '');
                            return origXhrOpen.apply(this, arguments);
                        };
                        XMLHttpRequest.prototype.send = function(data) {
                            if (shouldInjectBypassHeader(this._url)) {
                                try {
                                    this.setRequestHeader('X-Forwarded-For', bypassIp);
                                } catch(e) {}
                            }
                            if (window.__cpExitPreviewObserveUntil && Date.now() < window.__cpExitPreviewObserveUntil) {
                                try {
                                    const capUrl = this._url;
                                    const capMethod = this._method || 'GET';
                                    this.addEventListener('loadend', function() {
                                        if (window.__cpEmitExitPreviewNet) {
                                            window.__cpEmitExitPreviewNet(capUrl, 'XHR_' + capMethod + '_' + (this.status || 0));
                                        }
                                    }, { once: true });
                                } catch (xe) {}
                            }
                            return origXhrSend.apply(this, arguments);
                        };
                        if (navigator && typeof navigator.sendBeacon === 'function') {
                            const origBeacon = navigator.sendBeacon.bind(navigator);
                            navigator.sendBeacon = function(url, data) {
                                if (window.__cpExitPreviewObserveUntil && Date.now() < window.__cpExitPreviewObserveUntil) {
                                    if (window.__cpEmitExitPreviewNet) {
                                        window.__cpEmitExitPreviewNet(url, 'BEACON');
                                    }
                                }
                                return origBeacon(url, data);
                            };
                        }
                    } catch(e) {
                        console.error("Failed to setup fetch/xhr interceptor", e);
                    }

                    // ==========================================
                    // 2. Dynamic Geolocation matching active Bypass country
                    // ==========================================
                    try {
                        const origGeoGet = navigator.geolocation && navigator.geolocation.getCurrentPosition
                            ? navigator.geolocation.getCurrentPosition.bind(navigator.geolocation)
                            : null;
                        const origGeoWatch = navigator.geolocation && navigator.geolocation.watchPosition
                            ? navigator.geolocation.watchPosition.bind(navigator.geolocation)
                            : null;
                        function buildTargetGeoPosition() {
                            const cc = String(targetCountry || 'JP').toUpperCase();
                            const pair = COUNTRY_GEO_COORDS[cc] || COUNTRY_GEO_COORDS.JP;
                            return {
                                coords: {
                                    latitude: pair[0],
                                    longitude: pair[1],
                                    accuracy: 18,
                                    altitude: null,
                                    altitudeAccuracy: null,
                                    heading: null,
                                    speed: null
                                },
                                timestamp: Date.now()
                            };
                        }
                        if (navigator.geolocation) {
                            navigator.geolocation.getCurrentPosition = function(success, error, opts) {
                                if (isActiveBypass()) {
                                    if (success) success(buildTargetGeoPosition());
                                    return;
                                }
                                if (origGeoGet) origGeoGet(success, error, opts);
                            };
                            navigator.geolocation.watchPosition = function(success, error, opts) {
                                if (isActiveBypass()) {
                                    if (success) success(buildTargetGeoPosition());
                                    return 1;
                                }
                                return origGeoWatch ? origGeoWatch(success, error, opts) : 1;
                            };
                        }
                    } catch(e) {}

                    // ==========================================
                    // 3. In-WebView Live IP & Region probe
                    // ==========================================
                    setTimeout(async function() {
                        if (location.hostname && (location.hostname.indexOf('xbox.com') !== -1 || location.hostname.indexOf('live.com') !== -1 || location.hostname.indexOf('microsoft') !== -1)) {
                            return;
                        }
                        try {
                            const res = await window.fetch('https://api.country.is/');
                            if (res.ok) {
                                const geo = await res.json();
                                notify('onWebViewIpDetected', JSON.stringify(geo));
                            }
                        } catch(e) {
                            try {
                                const res2 = await window.fetch('https://ipwho.is/');
                                if (res2.ok) {
                                    const geo2 = await res2.json();
                                    notify('onWebViewIpDetected', JSON.stringify(geo2));
                                }
                            } catch(err) {}
                        }
                    }, 1500);

                    // ==========================================
                    // 4. Hook MediaCapabilities & RTCPeerConnection for Hardware Decode Priority, SDP Munging & Telemetry
                    // ==========================================
                    try {
                        const hwCodecCaps = {
                            h264Baseline: ${hwCaps.hwH264Baseline},
                            h264Main: ${hwCaps.hwH264Main},
                            h264High: ${hwCaps.hwH264High},
                            vp9: ${hwCaps.hwVp9},
                            av1: ${hwCaps.hwAv1}
                        };
                        window.__hwCodecCaps = hwCodecCaps;
                        if (navigator.mediaCapabilities && typeof navigator.mediaCapabilities.decodingInfo === 'function') {
                            const origDecodingInfo = navigator.mediaCapabilities.decodingInfo.bind(navigator.mediaCapabilities);
                            navigator.mediaCapabilities.decodingInfo = async function(config) {
                                try {
                                    if (config && config.video && config.video.contentType) {
                                        const ct = config.video.contentType.toLowerCase();
                                        // Giữ nguyên đánh giá MediaCapabilities thật của Chromium cho H.264 (Baseline/Main/High)
                                        // để chọn đúng hồ sơ phần cứng tối ưu cho từng dòng chip, không báo sai powerEfficient.
                                        // Chỉ tắt VP9 / AV1 khi thiết bị thực sự không có bộ giải mã phần cứng cho chúng.
                                        if (ct.indexOf('vp9') !== -1) {
                                            if (!hwCodecCaps.vp9) {
                                                return { supported: false, smooth: false, powerEfficient: false };
                                            }
                                            return origDecodingInfo(config);
                                        }
                                        if (ct.indexOf('av01') !== -1 || ct.indexOf('av1') !== -1) {
                                            if (!hwCodecCaps.av1) {
                                                return { supported: false, smooth: false, powerEfficient: false };
                                            }
                                            return origDecodingInfo(config);
                                        }
                                    }
                                } catch(mcErr) {}
                                return origDecodingInfo(config);
                            };
                        }
                    } catch(e) {}

                    function prioritizeHardwareH264Codecs(pc) {
                        try {
                            if (!pc || !window.RTCRtpReceiver || typeof RTCRtpReceiver.getCapabilities !== 'function') return;
                            const caps = RTCRtpReceiver.getCapabilities('video');
                            if (!caps || !Array.isArray(caps.codecs) || caps.codecs.length === 0) return;

                            const hwCaps = window.__hwCodecCaps || {};
                            const np = window.__networkProfile || {};
                            const preferFastDecode = !!(
                                np.preferLowLatencyDecode ||
                                np.isCellular ||
                                np.lowEndDeviceMode ||
                                window.__deviceThermalThrottled
                            );

                            // Phân loại H.264 theo độ trễ giải mã thực tế trên Android MediaCodec:
                            // - Constrained Baseline (42e0/4200) & Main (4d00): không trễ sắp xếp B-frame, giải mã 4-8ms
                            // - High Profile (6400): nặng hơn nhiều trên chip di động (15-30ms), chỉ đẩy lên đầu khi dùng Wi-Fi 1080p Cao/Rất cao
                            const h264Baseline = [];
                            const h264Main = [];
                            const h264High = [];
                            const h264Other = [];
                            const fecCodecs = [];
                            const hwOtherCodecs = [];
                            const swFallbackCodecs = [];

                            for (let i = 0; i < caps.codecs.length; i++) {
                                const c = caps.codecs[i];
                                const mime = (c.mimeType || '').toLowerCase();
                                if (mime === 'video/h264') {
                                    const fmtp = (c.sdpFmtpLine || '').toLowerCase();
                                    const m = fmtp.match(/profile-level-id=([0-9a-f]{4})/);
                                    const pid = m ? m[1] : '';
                                    if (pid.startsWith('42e0') || pid.startsWith('4200')) {
                                        h264Baseline.push(c);
                                    } else if (pid.startsWith('4d00') || pid.startsWith('4d40')) {
                                        h264Main.push(c);
                                    } else if (pid.startsWith('6400')) {
                                        h264High.push(c);
                                    } else {
                                        h264Other.push(c);
                                    }
                                } else if (mime === 'video/rtx' || mime === 'video/red' || mime === 'video/ulpfec') {
                                    fecCodecs.push(c);
                                } else if (!preferFastDecode && ((mime === 'video/vp9' && hwCaps.vp9) || (mime === 'video/av1' && hwCaps.av1))) {
                                    hwOtherCodecs.push(c);
                                } else {
                                    swFallbackCodecs.push(c);
                                }
                            }
                            const orderedH264 = preferFastDecode
                                ? h264Baseline.concat(h264Main, h264Other, h264High)
                                : h264High.concat(h264Main, h264Baseline, h264Other);
                            if (orderedH264.length === 0) return;
                            const sortedCodecs = orderedH264.concat(fecCodecs, hwOtherCodecs, swFallbackCodecs);

                            const transceivers = pc.getTransceivers ? pc.getTransceivers() : [];
                            for (let i = 0; i < transceivers.length; i++) {
                                const t = transceivers[i];
                                if (t && typeof t.setCodecPreferences === 'function') {
                                    const receiverKind = t.receiver && t.receiver.track ? t.receiver.track.kind : '';
                                    const senderKind = t.sender && t.sender.track ? t.sender.track.kind : '';
                                    if (receiverKind === 'video' || senderKind === 'video') {
                                        try { t.setCodecPreferences(sortedCodecs); } catch( prefErr ) {}
                                    }
                                }
                            }
                        } catch(e) {}
                    }

                    function mungeSdpForLowLatencyHardwareDecode(rawSdp) {
                        if (!rawSdp || typeof rawSdp !== 'string') return rawSdp;
                        try {
                            let sdp = rawSdp;
                            const gt = window.__graphicsTuning || {};
                            const np = window.__networkProfile || {};
                            const isLowEndMode = !!(gt.lowEndDeviceMode || np.lowEndDeviceMode || window.__deviceThermalThrottled);
                            const isCellularMode = !!np.isCellular;
                            const preferFastDecode = !!np.preferLowLatencyDecode;
                            const rawMbps = isLowEndMode ? 5 : (np.targetBitrate ? np.targetBitrate : $effectiveBitrateMbps);
                            const maxSafeMbps = isLowEndMode ? 5 : (isCellularMode ? 6 : (preferFastDecode ? 10 : 18));
                            const activeMbps = Math.max(3.5, Math.min(maxSafeMbps, Number(rawMbps) || 6));
                            const targetKbps = Math.round(activeMbps * 1000);
                            const targetBps = targetKbps * 1000;

                            // Chuẩn RFC 4566 Section 5: kìm trần b=AS / b=TIAS thật sự (ghi đè nếu bản gốc cao hơn)
                            // và bổ sung x-google-max-bitrate để Chromium/Xbox thực sự giới hạn tải giải mã & băng thông 4G.
                            const videoIdx = sdp.indexOf('m=video ');
                            if (videoIdx !== -1) {
                                const beforeVideo = sdp.substring(0, videoIdx);
                                const fromVideo = sdp.substring(videoIdx);
                                const nextMediaRelIdx = fromVideo.substring(8).search(/\r?\nm=/);
                                let videoSection = nextMediaRelIdx !== -1 ? fromVideo.substring(0, nextMediaRelIdx + 8) : fromVideo;
                                const afterVideo = nextMediaRelIdx !== -1 ? fromVideo.substring(nextMediaRelIdx + 8) : '';

                                const hasAs = /^b=AS:\d+/m.test(videoSection);
                                const hasTias = /^b=TIAS:\d+/m.test(videoSection);
                                if (hasAs) {
                                    videoSection = videoSection.replace(/^b=AS:(\d+)(\r?)$/gm, function(_, cur, cr) {
                                        const curNum = parseInt(cur, 10) || targetKbps;
                                        return 'b=AS:' + Math.min(curNum, targetKbps) + (cr || '');
                                    });
                                }
                                if (hasTias) {
                                    videoSection = videoSection.replace(/^b=TIAS:(\d+)(\r?)$/gm, function(_, cur, cr) {
                                        const curNum = parseInt(cur, 10) || targetBps;
                                        return 'b=TIAS:' + Math.min(curNum, targetBps) + (cr || '');
                                    });
                                }
                                if (!hasAs && !hasTias) {
                                    if (/c=IN [^\r\n]+\r?\n/.test(videoSection)) {
                                        videoSection = videoSection.replace(/(c=IN [^\r\n]+\r?\n)/, '$1b=AS:' + targetKbps + '\r\n');
                                    } else {
                                        videoSection = videoSection.replace(/(m=video [^\r\n]+\r?\n)/, '$1b=AS:' + targetKbps + '\r\n');
                                    }
                                }

                                // Kìm x-google-max-bitrate trên các dòng fmtp của H.264 trong m=video
                                const h264Pts = {};
                                const rtpmapRe = /a=rtpmap:(\d+)\s+H264\/90000/gi;
                                let rm;
                                while ((rm = rtpmapRe.exec(videoSection)) !== null) {
                                    h264Pts[rm[1]] = true;
                                }
                                videoSection = videoSection.replace(/^(a=fmtp:(\d+)\s+[^\r\n]+)(\r?)$/gm, function(full, line, pt, cr) {
                                    if (!h264Pts[pt]) return full;
                                    if (/x-google-max-bitrate=(\d+)/.test(line)) {
                                        return line.replace(/x-google-max-bitrate=(\d+)/, function(_, cur) {
                                            return 'x-google-max-bitrate=' + Math.min(parseInt(cur, 10) || targetKbps, targetKbps);
                                        }) + (cr || '');
                                    }
                                    return line + ';x-google-max-bitrate=' + targetKbps + (cr || '');
                                });

                                sdp = beforeVideo + videoSection + afterVideo;
                            }

                            if (isLowEndMode && window.__pauseTranslator) {
                                window.__pauseTranslator();
                            }

                            return sdp;
                        } catch(e) {
                            return rawSdp;
                        }
                    }

                    window.__lastTelemetrySentAt = 0;
                    window.__lastSentTelemetrySnapshot = null;

                    function attachPeerConnectionHooks(pc) {
                        if (!pc || pc.__cpHooked) return pc;
                        pc.__cpHooked = true;

                        if (window.__activeStatsIntervalId) {
                            clearInterval(window.__activeStatsIntervalId);
                            window.__activeStatsIntervalId = null;
                        }
                        window.__activePeerConnection = pc;
                        window.__allPeerConnections = window.__allPeerConnections || [];
                        if (window.__allPeerConnections.indexOf(pc) === -1) {
                            window.__allPeerConnections.push(pc);
                        }
                        if (window.__allPeerConnections.length > 8) {
                            window.__allPeerConnections.shift();
                        }

                        pc.addEventListener('track', function(evt) {
                            try {
                                if (evt.track) {
                                    window.__activeWebRtcTracks = window.__activeWebRtcTracks || {};
                                    window.__activeWebRtcTracks[evt.track.kind] = evt.track;
                                    if (evt.track.kind === 'audio') {
                                        window.__capturedGameAudioTrack = evt.track;
                                    }
                                    if (evt.receiver && (evt.track.kind === 'video' || evt.track.kind === 'audio')) {
                                        applyReceiverBufferTarget(evt.receiver, evt.track.kind, null);
                                    }
                                }
                                if (evt.streams && evt.streams[0]) {
                                    window.__activeWebRtcMediaStream = evt.streams[0];
                                    const aTr = evt.streams[0].getAudioTracks ? evt.streams[0].getAudioTracks() : [];
                                    if (aTr && aTr.length > 0 && aTr[0].readyState === 'live') {
                                        window.__capturedGameAudioTrack = aTr[0];
                                    }
                                }
                            } catch(trackErr) {}
                        });

                        let statsIntervalId = null;
                        function stopStatsPolling() {
                            if (statsIntervalId !== null) {
                                clearInterval(statsIntervalId);
                                if (window.__activeStatsIntervalId === statsIntervalId) {
                                    window.__activeStatsIntervalId = null;
                                }
                                statsIntervalId = null;
                            }
                        }

                        pc.addEventListener('iceconnectionstatechange', function() {
                            const state = pc.iceConnectionState;
                            if (state === 'disconnected' || state === 'closed' || state === 'failed') {
                                stopStatsPolling();
                                if (window.__activePeerConnection === pc) {
                                    window.__activePeerConnection = null;
                                }
                                notify('onStreamDisconnected', 'ice_closed');
                            }
                        });
                        pc.addEventListener('connectionstatechange', function() {
                            const state = pc.connectionState;
                            if (state === 'disconnected' || state === 'closed' || state === 'failed') {
                                stopStatsPolling();
                                if (window.__activePeerConnection === pc) {
                                    window.__activePeerConnection = null;
                                }
                                notify('onStreamDisconnected', 'pc_closed');
                            }
                        });

                        let lastBytes = 0;
                        let lastTimestamp = Date.now();
                        let lastFrames = 0;
                        let lastTotalDecodeTime = 0;
                        let lastFramesDecodedForDecode = 0;
                        let smoothedDecodeMs = 0.0;
                        let lastJitterBufferDelay = 0;
                        let lastJitterBufferEmitted = 0;
                        let lastStunResponses = 0;
                        let lastTotalRttSec = 0.0;
                        // Chẩn đoán nội bộ độ trễ hình ảnh (chỉ đọc/ghi log, không đổi hành vi)
                        let diagLastJbTarget = 0.0;
                        let diagLastJbMin = 0.0;
                        let diagLastJbEmitted = 0;
                        let diagLastProcDelay = 0.0;
                        let diagLastAssemblyTime = 0.0;
                        let diagLastAssembledFrames = 0;
                        let diagLastAudioJbDelay = 0.0;
                        let diagLastAudioJbEmitted = 0;
                        let diagLastNack = 0;
                        let diagLastPli = 0;
                        let diagLastKeyFrames = 0;
                        let diagLastFreezes = 0;
                        let diagLastDropped = 0;
                        let diagLastJbMs = 0.0;
                        let diagLastSentAt = 0;
                        let diagLastDecodeTime = 0.0;
                        let diagLastDecodeFrames = 0;
                        let diagLastRvfc = null;
                        let diagRvfcPending = false;

                        statsIntervalId = setInterval(async function() {
                            if (pc.connectionState === 'closed' || pc.connectionState === 'failed' ||
                                pc.iceConnectionState === 'closed' || pc.iceConnectionState === 'failed') {
                                stopStatsPolling();
                                return;
                            }
                            if (document.hidden || window.__appInBackground) return;
                            try {
                                const stats = await pc.getStats();
                                let currentBytes = 0;
                                let rtt = 0;
                                let nominatedRtt = 0;
                                let jitter = 0;
                                let packetsLost = 0;
                                let packetsReceived = 0;
                                let framesDecoded = 0;
                                let framesDropped = 0;
                                let freezeCount = 0;
                                let totalFreezesDurationSec = 0.0;
                                let rawJitterBufferDelay = 0.0;
                                let rawJitterBufferEmitted = 0;
                                let currentTotalDecodeTime = 0;
                                let nativeFps = 0;
                                let diagJbTarget = 0.0;
                                let diagJbMin = 0.0;
                                let diagProcDelay = 0.0;
                                let diagAssemblyTime = 0.0;
                                let diagAssembledFrames = 0;
                                let diagDecoderImpl = '';
                                let diagCodecId = '';
                                let diagNack = 0;
                                let diagPli = 0;
                                let diagKeyFrames = 0;
                                let diagFramesReceived = 0;
                                let diagAudioBytes = 0;
                                let diagAudioJbDelay = 0.0;
                                let diagAudioJbEmitted = 0;
                                const diagCodecsById = {};

                                let selectedPairId = null;
                                stats.forEach(report => {
                                    if (report.type === 'transport' && report.selectedCandidatePairId) {
                                        selectedPairId = report.selectedCandidatePairId;
                                    } else if (report.type === 'codec' && report.id) {
                                        diagCodecsById[report.id] = {
                                            mime: report.mimeType || '',
                                            fmtp: report.sdpFmtpLine || ''
                                        };
                                    }
                                });

                                stats.forEach(report => {
                                    if (report.type === 'inbound-rtp' && (report.kind === 'video' || report.mediaType === 'video' || (!report.kind && report.framesDecoded !== undefined))) {
                                        const rptBytes = report.bytesReceived || 0;
                                        const rptFrames = report.framesDecoded || 0;
                                        // Chỉ lấy thông số từ luồng video chính đang hoạt động (tránh ghi đè bởi SSRC phụ có 0 frame)
                                        if (rptFrames >= framesDecoded && rptBytes >= currentBytes) {
                                            currentBytes = rptBytes;
                                            packetsLost = report.packetsLost || 0;
                                            packetsReceived = report.packetsReceived || 0;
                                            if (report.jitter !== undefined) {
                                                jitter = Math.round(report.jitter * 1000);
                                            }
                                            framesDecoded = rptFrames;
                                            framesDropped = report.framesDropped || 0;
                                            if (report.freezeCount !== undefined) {
                                                freezeCount = report.freezeCount;
                                            }
                                            if (report.totalFreezesDuration !== undefined) {
                                                totalFreezesDurationSec = parseFloat(Number(report.totalFreezesDuration).toFixed(2));
                                            }
                                            if (report.jitterBufferDelay !== undefined) {
                                                rawJitterBufferDelay = report.jitterBufferDelay;
                                            }
                                            if (report.jitterBufferEmittedCount !== undefined) {
                                                rawJitterBufferEmitted = report.jitterBufferEmittedCount;
                                            }
                                            if (report.framesPerSecond !== undefined && report.framesPerSecond > 0) {
                                                nativeFps = Math.round(report.framesPerSecond);
                                            }
                                            if (report.totalDecodeTime !== undefined) {
                                                currentTotalDecodeTime = report.totalDecodeTime;
                                            }
                                            if (report.jitterBufferTargetDelay !== undefined) diagJbTarget = report.jitterBufferTargetDelay;
                                            if (report.jitterBufferMinimumDelay !== undefined) diagJbMin = report.jitterBufferMinimumDelay;
                                            if (report.totalProcessingDelay !== undefined) diagProcDelay = report.totalProcessingDelay;
                                            if (report.totalAssemblyTime !== undefined) diagAssemblyTime = report.totalAssemblyTime;
                                            if (report.framesAssembledFromMultiplePackets !== undefined) diagAssembledFrames = report.framesAssembledFromMultiplePackets;
                                            if (report.decoderImplementation) diagDecoderImpl = String(report.decoderImplementation);
                                            if (report.codecId) diagCodecId = String(report.codecId);
                                            if (report.nackCount !== undefined) diagNack = report.nackCount;
                                            if (report.pliCount !== undefined) diagPli = report.pliCount;
                                            if (report.keyFramesDecoded !== undefined) diagKeyFrames = report.keyFramesDecoded;
                                            if (report.framesReceived !== undefined) diagFramesReceived = report.framesReceived;
                                        }
                                    } else if (report.type === 'inbound-rtp' && (report.kind === 'audio' || report.mediaType === 'audio')) {
                                        const aBytes = report.bytesReceived || 0;
                                        if (aBytes >= diagAudioBytes) {
                                            diagAudioBytes = aBytes;
                                            if (report.jitterBufferDelay !== undefined) diagAudioJbDelay = report.jitterBufferDelay;
                                            if (report.jitterBufferEmittedCount !== undefined) diagAudioJbEmitted = report.jitterBufferEmittedCount;
                                        }
                                    } else if (report.type === 'candidate-pair' && (report.state === 'succeeded' || report.nominated || (selectedPairId && report.id === selectedPairId))) {
                                        const isActivePair = (selectedPairId && report.id === selectedPairId) || report.nominated === true;
                                        let pairRtt = 0;
                                        if (report.currentRoundTripTime !== undefined && report.currentRoundTripTime > 0) {
                                            pairRtt = Math.round(report.currentRoundTripTime * 1000);
                                        } else if (report.responsesReceived !== undefined && report.totalRoundTripTime !== undefined &&
                                            report.responsesReceived > lastStunResponses && lastStunResponses > 0 &&
                                            report.totalRoundTripTime >= lastTotalRttSec) {
                                            const deltaResp = report.responsesReceived - lastStunResponses;
                                            const deltaRttSec = report.totalRoundTripTime - lastTotalRttSec;
                                            if (deltaResp > 0 && deltaRttSec > 0) {
                                                pairRtt = Math.round((deltaRttSec / deltaResp) * 1000);
                                            }
                                        } else if (report.roundTripTime !== undefined && report.roundTripTime > 0) {
                                            pairRtt = Math.round(report.roundTripTime * 1000);
                                        }
                                        if (isActivePair && report.responsesReceived !== undefined) {
                                            lastStunResponses = report.responsesReceived;
                                            if (report.totalRoundTripTime !== undefined) {
                                                lastTotalRttSec = report.totalRoundTripTime;
                                            }
                                        }
                                        if (pairRtt > 0) {
                                            if (isActivePair) {
                                                nominatedRtt = pairRtt;
                                            } else if (rtt === 0) {
                                                rtt = pairRtt;
                                            }
                                        }
                                    } else if (report.type === 'remote-inbound-rtp' && report.roundTripTime !== undefined && report.roundTripTime > 0) {
                                        if (rtt === 0) {
                                            rtt = Math.round(report.roundTripTime * 1000);
                                        }
                                    }
                                });

                                if (nominatedRtt > 0) {
                                    rtt = nominatedRtt;
                                }

                                const now = Date.now();
                                const timeDiff = (now - lastTimestamp) / 1000;
                                let bitrateMbps = 0.0;
                                let fps = nativeFps;
                                if (timeDiff > 0 && lastBytes > 0 && currentBytes >= lastBytes) {
                                    bitrateMbps = parseFloat((((currentBytes - lastBytes) * 8) / (timeDiff * 1000000)).toFixed(2));
                                    if (fps <= 0 && lastFrames > 0 && framesDecoded >= lastFrames) {
                                        fps = Math.round((framesDecoded - lastFrames) / timeDiff);
                                    }
                                    if (fps > 120) fps = 120;
                                }
                                lastBytes = currentBytes;
                                lastTimestamp = now;
                                lastFrames = framesDecoded;

                                // Đo thời gian giải mã phần cứng thực tế kết hợp lọc nhiễu khi ít khung hình (màn hình chờ / chuyển cảnh)
                                let decodeTimeMs = smoothedDecodeMs;
                                if (lastTotalDecodeTime > 0 && currentTotalDecodeTime >= lastTotalDecodeTime &&
                                    lastFramesDecodedForDecode > 0 && framesDecoded > lastFramesDecodedForDecode) {
                                    const deltaDecodeSec = currentTotalDecodeTime - lastTotalDecodeTime;
                                    const deltaFrames = framesDecoded - lastFramesDecodedForDecode;
                                    // Chỉ cập nhật phép chia khi có từ 12 khung hình giải mã trở lên trong chu kỳ để tránh sai số vọt ảo lúc chuyển cảnh
                                    if (deltaFrames >= 12 && deltaDecodeSec >= 0) {
                                        const rawDecodeMs = Math.min(28.0, Math.max(0.5, (deltaDecodeSec / deltaFrames) * 1000.0));
                                        smoothedDecodeMs = smoothedDecodeMs > 0.0
                                            ? (smoothedDecodeMs * 0.70 + rawDecodeMs * 0.30)
                                            : rawDecodeMs;
                                        decodeTimeMs = parseFloat(smoothedDecodeMs.toFixed(1));
                                        lastTotalDecodeTime = currentTotalDecodeTime;
                                        lastFramesDecodedForDecode = framesDecoded;
                                    }
                                } else if (lastFramesDecodedForDecode === 0 && framesDecoded > 0) {
                                    lastTotalDecodeTime = currentTotalDecodeTime;
                                    lastFramesDecodedForDecode = framesDecoded;
                                }

                                // Measure real WebRTC jitter buffer delay (ms)
                                let jitterBufferDelayMs = 0.0;
                                if (rawJitterBufferEmitted > lastJitterBufferEmitted && rawJitterBufferDelay >= lastJitterBufferDelay && lastJitterBufferEmitted > 0) {
                                    const dDelay = rawJitterBufferDelay - lastJitterBufferDelay;
                                    const dEmitted = rawJitterBufferEmitted - lastJitterBufferEmitted;
                                    if (dEmitted > 0) {
                                        jitterBufferDelayMs = parseFloat(((dDelay / dEmitted) * 1000.0).toFixed(1));
                                    }
                                } else if (rawJitterBufferEmitted > 0 && rawJitterBufferDelay > 0) {
                                    jitterBufferDelayMs = parseFloat(((rawJitterBufferDelay / rawJitterBufferEmitted) * 1000.0).toFixed(1));
                                }
                                lastJitterBufferDelay = rawJitterBufferDelay;
                                lastJitterBufferEmitted = rawJitterBufferEmitted;

                                // Fallback to <video> playback quality if inbound-rtp frames were not populated yet
                                const vEl = findActiveStreamVideo();
                                if (vEl && !vEl.paused && vEl.videoWidth > 0) {
                                    if (typeof vEl.getVideoPlaybackQuality === 'function') {
                                        const q = vEl.getVideoPlaybackQuality();
                                        if (q && q.totalVideoFrames > 0) {
                                            if (fps <= 0 && vEl.__lastQFrames > 0 && vEl.__lastQTs > 0) {
                                                const dt = (now - vEl.__lastQTs) / 1000;
                                                if (dt > 0 && q.totalVideoFrames >= vEl.__lastQFrames) {
                                                    fps = Math.min(120, Math.round((q.totalVideoFrames - vEl.__lastQFrames) / dt));
                                                }
                                            }
                                            vEl.__lastQFrames = q.totalVideoFrames;
                                            vEl.__lastQTs = now;
                                            if (framesDropped <= 0 && q.droppedVideoFrames > 0) {
                                                framesDropped = q.droppedVideoFrames;
                                            }
                                        }
                                    }
                                }

                                const totalPackets = packetsReceived + packetsLost;
                                const lostPercent = totalPackets > 0 ? parseFloat(((packetsLost / totalPackets) * 100).toFixed(1)) : 0.0;

                                // Only mark stream connected once REAL video frames are decoded (never while the green rocket ship is still warming up!)
                                if ((framesDecoded > 3 || (fps > 0 && currentBytes > 40000)) && !notifiedStreamConnection) {
                                    notifiedStreamConnection = true;
                                    notify('onStreamConnected', 'webrtc_frames_active');
                                }

                                if (fps > 0 || currentBytes > 0 || rtt > 0) {
                                    window.__lastKnownRttMs = rtt;
                                    window.__lastKnownJitterMs = jitter;

                                    const decImplLow = (diagDecoderImpl || '').toLowerCase();
                                    const isSwDecoder = !!(decImplLow && (
                                        decImplLow.indexOf('ffmpeg') !== -1 ||
                                        decImplLow.indexOf('openh264') !== -1 ||
                                        decImplLow.indexOf('libvpx') !== -1 ||
                                        decImplLow.indexOf('dav1d') !== -1 ||
                                        decImplLow.indexOf('c2.android') !== -1 ||
                                        decImplLow.indexOf('omx.google') !== -1 ||
                                        decImplLow.indexOf('software') !== -1
                                    ));

                                    // Tự động tắt bộ lọc làm nét CSS ngay khi giải mã chậm (> 14.5ms) hoặc rơi vào giải mã phần mềm
                                    // để trả <video> về đường xuất hình phần cứng trực tiếp (zero-copy Hardware Overlay).
                                    const prevSnap = window.__lastSentTelemetrySnapshot;
                                    const hasRealDropOrLowFps = (fps > 0 && fps < 54) || (prevSnap && framesDropped > prevSnap.framesDropped + 1);
                                    if (isSwDecoder || decodeTimeMs > 14.5 || (decodeTimeMs > 13.0 && hasRealDropOrLowFps)) {
                                        window.__highDecodeStreakForClarity = (window.__highDecodeStreakForClarity || 0) + 1;
                                        if ((isSwDecoder || window.__highDecodeStreakForClarity >= 3) && window.__clarityBoostActive && window.__setClarityPreset) {
                                            window.__highDecodeStreakForClarity = 0;
                                            window.__clarityBoostActive = false;
                                            window.__setClarityPreset('OFF');
                                            notify('onClarityAutoDisabled', String(decodeTimeMs));
                                        }
                                    } else if (decodeTimeMs <= 12.5) {
                                        window.__highDecodeStreakForClarity = 0;
                                    }

                                    const prev = window.__lastSentTelemetrySnapshot;
                                    const elapsedSinceSent = now - (window.__lastTelemetrySentAt || 0);
                                    const isOverThreshold = (isSwDecoder || decodeTimeMs > 14.5 || jitter > 15 || (prev && framesDropped > prev.framesDropped) || lostPercent > 2.0);
                                    const hasMeaningfulDelta = !prev ||
                                        elapsedSinceSent >= 4500 ||
                                        (isOverThreshold && elapsedSinceSent >= 2000) ||
                                        Math.abs(fps - prev.fps) >= 3 ||
                                        Math.abs(rtt - prev.rttMs) >= Math.max(4, Math.round(prev.rttMs * 0.05)) ||
                                        Math.abs(jitter - prev.jitterMs) >= 3 ||
                                        Math.abs(decodeTimeMs - prev.decodeTimeMs) >= 1.0 ||
                                        framesDropped !== prev.framesDropped ||
                                        freezeCount !== prev.freezeCount ||
                                        isSwDecoder !== !!prev.isSwDecoder;

                                    if (hasMeaningfulDelta) {
                                        window.__lastTelemetrySentAt = now;
                                        const payloadObj = {
                                            hasStatsSample: true,
                                            fps: fps,
                                            bitrateMbps: bitrateMbps,
                                            decodeTimeMs: decodeTimeMs,
                                            rttMs: rtt,
                                            jitterMs: jitter,
                                            packetsLostPercent: lostPercent,
                                            framesDropped: framesDropped,
                                            framesDecoded: framesDecoded,
                                            freezeCount: freezeCount,
                                            totalFreezesDurationSec: totalFreezesDurationSec,
                                            jitterBufferDelayMs: jitterBufferDelayMs,
                                            isSwDecoder: isSwDecoder
                                        };
                                        window.__lastSentTelemetrySnapshot = payloadObj;
                                        notify('onStreamTelemetry', JSON.stringify(payloadObj));
                                    }

                                    // Ghi log chẩn đoán nội bộ theo chuỗi thời gian (không hiện UI, không đổi hành vi)
                                    try {
                                        let jbTargetMs = 0.0;
                                        let jbMinMs = 0.0;
                                        let procMs = 0.0;
                                        let asmMs = 0.0;
                                        let rawDecUnclampedMs = 0.0;
                                        const dJbEmit = rawJitterBufferEmitted - diagLastJbEmitted;
                                        if (dJbEmit > 0 && diagLastJbEmitted > 0) {
                                            if (diagJbTarget >= diagLastJbTarget) jbTargetMs = parseFloat((((diagJbTarget - diagLastJbTarget) / dJbEmit) * 1000.0).toFixed(1));
                                            if (diagJbMin >= diagLastJbMin) jbMinMs = parseFloat((((diagJbMin - diagLastJbMin) / dJbEmit) * 1000.0).toFixed(1));
                                        }
                                        const dDecF = framesDecoded - diagLastDecodeFrames;
                                        if (dDecF > 0 && currentTotalDecodeTime >= diagLastDecodeTime && diagLastDecodeFrames > 0) {
                                            rawDecUnclampedMs = parseFloat((((currentTotalDecodeTime - diagLastDecodeTime) / dDecF) * 1000.0).toFixed(1));
                                            if (diagProcDelay >= diagLastProcDelay) procMs = parseFloat((((diagProcDelay - diagLastProcDelay) / dDecF) * 1000.0).toFixed(1));
                                        }
                                        const dAsmF = diagAssembledFrames - diagLastAssembledFrames;
                                        if (dAsmF > 0 && diagAssemblyTime >= diagLastAssemblyTime && diagLastAssembledFrames > 0) {
                                            asmMs = parseFloat((((diagAssemblyTime - diagLastAssemblyTime) / dAsmF) * 1000.0).toFixed(1));
                                        }
                                        let audioJbMs = 0.0;
                                        const dAudE = diagAudioJbEmitted - diagLastAudioJbEmitted;
                                        if (dAudE > 0 && diagAudioJbDelay >= diagLastAudioJbDelay && diagLastAudioJbEmitted > 0) {
                                            audioJbMs = parseFloat((((diagAudioJbDelay - diagLastAudioJbDelay) / dAudE) * 1000.0).toFixed(1));
                                        }
                                        const dNack = Math.max(0, diagNack - diagLastNack);
                                        const dPli = Math.max(0, diagPli - diagLastPli);
                                        const dKf = Math.max(0, diagKeyFrames - diagLastKeyFrames);
                                        const dFrz = Math.max(0, freezeCount - diagLastFreezes);
                                        const dDrp = Math.max(0, framesDropped - diagLastDropped);

                                        diagLastDecodeTime = currentTotalDecodeTime;
                                        diagLastDecodeFrames = framesDecoded;
                                        diagLastJbTarget = diagJbTarget;
                                        diagLastJbMin = diagJbMin;
                                        diagLastJbEmitted = rawJitterBufferEmitted;
                                        diagLastProcDelay = diagProcDelay;
                                        diagLastAssemblyTime = diagAssemblyTime;
                                        diagLastAssembledFrames = diagAssembledFrames;
                                        diagLastAudioJbDelay = diagAudioJbDelay;
                                        diagLastAudioJbEmitted = diagAudioJbEmitted;
                                        diagLastNack = diagNack;
                                        diagLastPli = diagPli;
                                        diagLastKeyFrames = diagKeyFrames;
                                        diagLastFreezes = freezeCount;
                                        diagLastDropped = framesDropped;

                                        const isDiagAnomaly = dFrz > 0 ||
                                            dDrp >= 5 ||
                                            rawDecUnclampedMs >= 16.0 ||
                                            Math.abs(jitterBufferDelayMs - diagLastJbMs) >= 50.0;
                                        if (vEl && !vEl.paused && typeof vEl.requestVideoFrameCallback === 'function' && !diagRvfcPending &&
                                            (isDiagAnomaly || diagLastSentAt === 0 || (now - diagLastSentAt >= 25000))) {
                                            diagRvfcPending = true;
                                            vEl.requestVideoFrameCallback(function(cbNow, meta) {
                                                diagRvfcPending = false;
                                                if (meta) {
                                                    const recvToPres = (typeof meta.receiveTime === 'number' && typeof meta.presentationTime === 'number')
                                                        ? parseFloat((meta.presentationTime - meta.receiveTime).toFixed(1)) : -1;
                                                    const presToExp = (typeof meta.expectedDisplayTime === 'number' && typeof meta.presentationTime === 'number')
                                                        ? parseFloat((meta.expectedDisplayTime - meta.presentationTime).toFixed(1)) : -1;
                                                    const procDur = (typeof meta.processingDuration === 'number')
                                                        ? parseFloat((meta.processingDuration * 1000.0).toFixed(1)) : -1;
                                                    diagLastRvfc = { r2p: recvToPres, p2e: presToExp, pd: procDur };
                                                }
                                            });
                                        }

                                        const shouldEmitDiag = (now - diagLastSentAt >= 30000) || isDiagAnomaly;
                                        if (shouldEmitDiag && framesDecoded > 0) {
                                            diagLastSentAt = now;
                                            diagLastJbMs = jitterBufferDelayMs;
                                            const codecInfo = diagCodecsById[diagCodecId] || null;
                                            let rxPlayout = null;
                                            let rxTarget = null;
                                            if (typeof pc.getReceivers === 'function') {
                                                const recs = pc.getReceivers();
                                                for (let ri = 0; ri < recs.length; ri++) {
                                                    if (recs[ri] && recs[ri].track && recs[ri].track.kind === 'video') {
                                                        if ('playoutDelayHint' in recs[ri]) rxPlayout = recs[ri].playoutDelayHint;
                                                        if ('jitterBufferTarget' in recs[ri]) rxTarget = recs[ri].jitterBufferTarget;
                                                        break;
                                                    }
                                                }
                                            }
                                            let cssFilter = '';
                                            try {
                                                if (vEl && window.getComputedStyle) {
                                                    const f = window.getComputedStyle(vEl).filter;
                                                    if (f && f !== 'none') cssFilter = f;
                                                }
                                            } catch(_) {}
                                            const clearedHint = window.__cpDiagClearedHint || null;
                                            if (clearedHint) window.__cpDiagClearedHint = null;
                                            notify('onLatencyDiagnostic', JSON.stringify({
                                                jbMs: jitterBufferDelayMs,
                                                jbTgtMs: jbTargetMs,
                                                jbMinMs: jbMinMs,
                                                audJbMs: audioJbMs,
                                                decRawMs: rawDecUnclampedMs,
                                                procMs: procMs,
                                                asmMs: asmMs,
                                                rttMs: rtt,
                                                jitMs: jitter,
                                                fps: fps,
                                                decImpl: diagDecoderImpl,
                                                codec: codecInfo ? (codecInfo.mime + (codecInfo.fmtp ? ';' + codecInfo.fmtp.slice(0, 48) : '')) : '',
                                                dNack: dNack,
                                                dPli: dPli,
                                                dKf: dKf,
                                                dFrz: dFrz,
                                                dDrp: dDrp,
                                                inFlight: Math.max(0, diagFramesReceived - framesDecoded - framesDropped),
                                                rxHint: rxPlayout,
                                                rxTgt: rxTarget,
                                                clrHint: clearedHint,
                                                rvfc: diagLastRvfc,
                                                cssFlt: cssFilter ? 1 : 0
                                            }));
                                        }
                                    } catch(_) {}
                                }
                            } catch(err) {}
                        }, 2500);
                        window.__activeStatsIntervalId = statsIntervalId;
                        return pc;
                    }

                    try {
                        const OrigPeerConnection = window.RTCPeerConnection;
                        if (OrigPeerConnection && OrigPeerConnection.prototype) {
                            // 1. Hook prototype methods so even if Xbox cached RTCPeerConnection constructor, every instance is captured!
                            const proto = OrigPeerConnection.prototype;
                            if (typeof proto.setRemoteDescription === 'function' && !proto.__cpProtoHooked) {
                                proto.__cpProtoHooked = true;
                                const origProtoSetRemote = proto.setRemoteDescription;
                                proto.setRemoteDescription = function(desc) {
                                    const self = this;
                                    try {
                                        attachPeerConnectionHooks(self);
                                    } catch (e) {}
                                    const res = origProtoSetRemote.apply(self, arguments);
                                    if (res && typeof res.then === 'function') {
                                        return res.then(function(val) {
                                            try { prioritizeHardwareH264Codecs(self); } catch (e) {}
                                            return val;
                                        });
                                    }
                                    try { prioritizeHardwareH264Codecs(self); } catch (e) {}
                                    return res;
                                };

                                if (typeof proto.createAnswer === 'function') {
                                    const origCreateAnswer = proto.createAnswer;
                                    proto.createAnswer = function() {
                                        const self = this;
                                        try {
                                            attachPeerConnectionHooks(self);
                                            prioritizeHardwareH264Codecs(self);
                                        } catch (e) {}
                                        const p = origCreateAnswer.apply(self, arguments);
                                        if (p && typeof p.then === 'function') {
                                            return p.then(function(answer) {
                                                try {
                                                    if (answer && answer.sdp) {
                                                        const munged = mungeSdpForLowLatencyHardwareDecode(answer.sdp);
                                                        return { type: answer.type, sdp: munged };
                                                    }
                                                } catch (e) {}
                                                return answer;
                                            });
                                        }
                                        return p;
                                    };
                                }

                                if (typeof proto.createOffer === 'function') {
                                    const origCreateOffer = proto.createOffer;
                                    proto.createOffer = function() {
                                        const self = this;
                                        try {
                                            attachPeerConnectionHooks(self);
                                            prioritizeHardwareH264Codecs(self);
                                        } catch (e) {}
                                        const p = origCreateOffer.apply(self, arguments);
                                        if (p && typeof p.then === 'function') {
                                            return p.then(function(offer) {
                                                try {
                                                    if (offer && offer.sdp) {
                                                        const munged = mungeSdpForLowLatencyHardwareDecode(offer.sdp);
                                                        return { type: offer.type, sdp: munged };
                                                    }
                                                } catch (e) {}
                                                return offer;
                                            });
                                        }
                                        return p;
                                    };
                                }

                                if (typeof proto.setLocalDescription === 'function') {
                                    const origProtoSetLocal = proto.setLocalDescription;
                                    proto.setLocalDescription = function(desc) {
                                        try {
                                            attachPeerConnectionHooks(this);
                                            prioritizeHardwareH264Codecs(this);
                                            if (desc && desc.sdp) {
                                                const munged = mungeSdpForLowLatencyHardwareDecode(desc.sdp);
                                                return origProtoSetLocal.call(this, { type: desc.type, sdp: munged });
                                            }
                                        } catch (e) {}
                                        return origProtoSetLocal.apply(this, arguments);
                                    };
                                }

                                if (typeof proto.addIceCandidate === 'function') {
                                    const origProtoAddIce = proto.addIceCandidate;
                                    proto.addIceCandidate = function(...iceArgs) {
                                        try { attachPeerConnectionHooks(this); } catch (e) {}
                                        return origProtoAddIce.apply(this, iceArgs);
                                    };
                                }
                            }

                            // 2. Also wrap window.RTCPeerConnection constructor
                            window.RTCPeerConnection = function(...args) {
                                const pc = new OrigPeerConnection(...args);
                                return attachPeerConnectionHooks(pc);
                            };
                            window.RTCPeerConnection.prototype = OrigPeerConnection.prototype;
                        }
                    } catch(e) {
                        console.error("Failed to hook RTCPeerConnection: " + e);
                    }

                    // ==========================================
                    // 5. Event-Driven SPA Navigation & Video Media Stream Detection
                    // ==========================================
                    let lastUrl = location.href;
                    let notifiedStreamConnection = false;
                    let regionCheckCountForUrl = 0;
                    const discoveredCardUrls = new Set();

                    function extractActiveGameDomMetadata(overrideUrl, clickedEl, forceLaunchFlag) {
                        try {
                            const href = overrideUrl || location.href;
                            const isGameOrLaunchUrl = href && (
                                href.indexOf('/play/games/') !== -1 ||
                                href.indexOf('/play/launch/') !== -1 ||
                                href.indexOf('/products/') !== -1 ||
                                href.indexOf('/launch/') !== -1
                            );
                            const isStreamActiveNow = !!window.__activePeerConnection || notifiedStreamConnection || !!forceLaunchFlag;
                            if (!isGameOrLaunchUrl && !isStreamActiveNow) return null;
                            let title = '';
                            if (clickedEl) {
                                title = (clickedEl.getAttribute('aria-label') || clickedEl.getAttribute('title') || clickedEl.innerText || '').trim();
                            }
                            if (!title || title.length < 2 || /^(play|chơi|chơi ngay|launch|cloud)$/i.test(title)) {
                                const h1 = document.querySelector('h1');
                                if (h1 && h1.textContent) title = h1.textContent.trim();
                            }
                            if (!title || title.length < 2) {
                                title = (document.title || '').replace(/\s*[•|\-–—]\s*Xbox.*$/i, '').trim();
                            }
                            let imgUrl = '';
                            if (clickedEl) {
                                const cardImg = clickedEl.querySelector('img[src]');
                                if (cardImg && cardImg.src) imgUrl = cardImg.src;
                            }
                            if (!imgUrl) {
                                const ogImg = document.querySelector('meta[property="og:image"]');
                                if (ogImg && ogImg.content) imgUrl = ogImg.content;
                            }
                            if (!imgUrl) {
                                const storeImg = document.querySelector('img[src*="store-images.s-microsoft.com"]');
                                if (storeImg && storeImg.src) imgUrl = storeImg.src;
                            }
                            const supportsTouch = !!document.querySelector('[aria-label*="touch" i], [data-testid*="touch" i]');
                            const isLaunch = (href && (href.indexOf('/play/launch/') !== -1 || href.indexOf('/launch/') !== -1)) || isStreamActiveNow;
                            return {
                                title: title || '',
                                url: href,
                                imageUrl: imgUrl || '',
                                supportsTouch: supportsTouch,
                                isLaunch: isLaunch
                            };
                        } catch(e) {
                            return null;
                        }
                    }

                    function rememberActiveGameUrlAndTitle(urlCandidate, titleCandidate) {
                        try {
                            const u = (urlCandidate || '').trim();
                            if (u && (u.indexOf('/products/') !== -1 || u.indexOf('/play/games/') !== -1 || u.indexOf('/games/') !== -1 || u.indexOf('/launch/') !== -1)) {
                                window.__cpLastActiveGameUrl = u;
                            }
                            const t = (titleCandidate || '').trim();
                            if (t && t.length >= 2 && !/^(xbox|xbox cloud gaming|xbox cloud game|play|chơi|chơi ngay)$/i.test(t)) {
                                window.__cpLastActiveGameTitle = t;
                            }
                        } catch (e) {}
                    }

                    function reportActiveWebGame(overrideUrl, clickedEl, forceLaunchFlag) {
                        const meta = extractActiveGameDomMetadata(overrideUrl, clickedEl, forceLaunchFlag);
                        if (meta) {
                            rememberActiveGameUrlAndTitle(meta.url, meta.title);
                            notify('onWebGameDetected', JSON.stringify(meta));
                        } else if (overrideUrl) {
                            rememberActiveGameUrlAndTitle(overrideUrl, '');
                        }
                    }

                    let lastReportedProfileKey = '';
                    let lastJumpBackCount = 0;

                    function scanVisibleCatalogGameCards() {
                        if (notifiedStreamConnection || location.href.indexOf('/play/launch/') !== -1 || location.href.indexOf('/launch/') !== -1 || !!window.__activePeerConnection) return;
                        try {
                            // 1. Detect Xbox Gamertag, Gamerpic & Subscription Tier from xbox.com/play header
                            const profileBtn = document.querySelector(
                                'button[aria-label*="Profile" i], button[aria-label*="Hồ sơ" i], button[data-testid*="profile" i], [data-testid*="gamerpic" i], [class*="ProfileButton" i]'
                            );
                            if (profileBtn) {
                                const avatarImg = profileBtn.querySelector('img[src]') || document.querySelector('img[alt*="gamerpic" i], img[class*="gamerpic" i], img[src*="ssl-images-microsoft.com"], img[src*="xboxlive.com"]');
                                const avatarSrc = avatarImg ? (avatarImg.currentSrc || avatarImg.src || '') : '';
                                let rawLabel = (profileBtn.getAttribute('aria-label') || profileBtn.innerText || (avatarImg ? avatarImg.alt : '') || '').trim();
                                rawLabel = rawLabel.replace(/^(profile|hồ sơ|account|tài khoản|open profile menu for)\s*[:\-]?\s*/i, '').split('\n')[0].trim();
                                if (rawLabel && rawLabel.length >= 2 && rawLabel.length <= 28 && !/sign\s*in|đăng\s*nhập/i.test(rawLabel)) {
                                    const subBadgeEl = document.querySelector('[class*=" ultimate" i], [data-testid*="ultimate" i], [aria-label*="Ultimate" i]');
                                    const tier = subBadgeEl ? 'Game Pass Ultimate' : 'Xbox Cloud Account';
                                    const pKey = rawLabel + '|' + avatarSrc;
                                    if (pKey !== lastReportedProfileKey) {
                                        lastReportedProfileKey = pKey;
                                        notify('onXboxProfileDetected', JSON.stringify({
                                            gamertag: rawLabel,
                                            avatarUrl: avatarSrc,
                                            tier: tier
                                        }));
                                    }
                                }
                            }

                            // 2. Detect "Jump back in" (Chơi gần đây trên Xbox Cloud) carousel
                            const sections = document.querySelectorAll('section, [aria-label*="Jump back in" i], [aria-label*="Recently played" i], [data-testid*="jump" i]');
                            const jumpItems = [];
                            for (let s = 0; s < sections.length; s++) {
                                const sec = sections[s];
                                const heading = sec.querySelector('h2, h3, [role="heading"]');
                                const hText = ((heading ? heading.innerText : '') + ' ' + (sec.getAttribute('aria-label') || '')).toLowerCase();
                                if (hText.indexOf('jump back in') !== -1 || hText.indexOf('recently played') !== -1 || hText.indexOf('tiếp tục') !== -1 || hText.indexOf('gần đây') !== -1) {
                                    const jLinks = sec.querySelectorAll('a[href*="/play/games/"], a[href*="/play/launch/"], a[href*="/products/"]');
                                    for (let j = 0; j < jLinks.length && jumpItems.length < 8; j++) {
                                        const ja = jLinks[j];
                                        const jHref = (ja.href || ja.getAttribute('href') || '').split('?')[0];
                                        if (!jHref) continue;
                                        const jImg = ja.querySelector('img[src]');
                                        const jImgSrc = jImg ? (jImg.currentSrc || jImg.src || '') : '';
                                        let jTitle = (ja.getAttribute('aria-label') || (jImg ? jImg.alt : '') || ja.innerText || '').trim();
                                        jTitle = jTitle.split('\n')[0].replace(/^(play|chơi)\s+/i, '').trim();
                                        jumpItems.push({ title: jTitle, url: jHref, imageUrl: jImgSrc });
                                    }
                                }
                            }
                            if (jumpItems.length > 0 && jumpItems.length !== lastJumpBackCount) {
                                lastJumpBackCount = jumpItems.length;
                                notify('onXboxJumpBackInDetected', JSON.stringify(jumpItems));
                            }

                            // 3. Scrape visible Xbox Cloud catalog game cards
                            const links = document.querySelectorAll('a[href*="/play/games/"], a[href*="/products/"]');
                            if (!links || links.length === 0) return;
                            const batch = [];
                            for (let i = 0; i < links.length && batch.length < 24; i++) {
                                const a = links[i];
                                const rawHref = a.href || a.getAttribute('href') || '';
                                if (!rawHref || (rawHref.indexOf('/play/games/') === -1 && rawHref.indexOf('/products/') === -1)) continue;
                                const cleanUrl = rawHref.split('?')[0];
                                if (discoveredCardUrls.has(cleanUrl)) continue;
                                const img = a.querySelector('img[src]');
                                const imgSrc = img ? (img.currentSrc || img.src || '') : '';
                                let title = (a.getAttribute('aria-label') || (img ? img.alt : '') || a.innerText || '').trim();
                                title = title.split('\n')[0].replace(/^(play|chơi)\s+/i, '').trim();
                                if (!title && !imgSrc) continue;
                                discoveredCardUrls.add(cleanUrl);
                                batch.push({
                                    title: title,
                                    url: cleanUrl,
                                    imageUrl: imgSrc,
                                    supportsTouch: !!(a.innerHTML && a.innerHTML.toLowerCase().indexOf('touch') !== -1)
                                });
                            }
                            if (batch.length > 0) {
                                notify('onCatalogCardsDiscovered', JSON.stringify(batch));
                            }
                        } catch(e) {}
                    }

                    if (location.href.indexOf('/play/launch/') !== -1 || location.href.indexOf('/launch/') !== -1) {
                        rememberActiveGameUrlAndTitle(location.href, document.title);
                        reportActiveWebGame(location.href, null, true);
                        notify('onGameLaunchInitiated', document.title || 'Xbox Game');
                    } else if (location.href.indexOf('/play/games/') !== -1 || location.href.indexOf('/products/') !== -1 || location.href.indexOf('/games/') !== -1) {
                        rememberActiveGameUrlAndTitle(location.href, document.title);
                        setTimeout(function() { reportActiveWebGame(location.href, null, false); }, 600);
                    }

                    function handleNavigationChange() {
                        if (location.href !== lastUrl) {
                            const wasInLaunch = lastUrl.indexOf('/play/launch/') !== -1 || lastUrl.indexOf('/launch/') !== -1;
                            const nowInLaunch = location.href.indexOf('/play/launch/') !== -1 || location.href.indexOf('/launch/') !== -1;
                            const nowInGamePage = location.href.indexOf('/play/games/') !== -1 || location.href.indexOf('/products/') !== -1 || location.href.indexOf('/games/') !== -1;
                            lastUrl = location.href;
                            notifiedStreamConnection = false;
                            regionCheckCountForUrl = 0;
                            if (nowInLaunch || nowInGamePage) {
                                rememberActiveGameUrlAndTitle(location.href, document.title);
                            }
                            notify('onUrlChanged', location.href);
                            if (nowInLaunch || nowInGamePage) {
                                reportActiveWebGame(location.href, null, nowInLaunch);
                                setTimeout(function() { reportActiveWebGame(location.href, null, nowInLaunch); }, 900);
                            }
                            if (nowInLaunch) {
                                notify('onGameLaunchInitiated', document.title || 'Xbox Game');
                            } else if (wasInLaunch && !nowInLaunch) {
                                window.__activePeerConnection = null;
                                removeFortniteMultiTouchClawCss();
                                const isLowEnd = !!(window.__networkProfile && window.__networkProfile.lowEndDeviceMode);
                                if (!isLowEnd && window.__resumeTranslator) {
                                    window.__resumeTranslator();
                                }
                            }
                        }
                    }

                    // Hook History API (pushState / replaceState) + popstate / hashchange for zero-overhead SPA tracking
                    try {
                        const origPushState = history.pushState;
                        const origReplaceState = history.replaceState;
                        if (origPushState) {
                            history.pushState = function() {
                                const ret = origPushState.apply(this, arguments);
                                handleNavigationChange();
                                return ret;
                            };
                        }
                        if (origReplaceState) {
                            history.replaceState = function() {
                                const ret = origReplaceState.apply(this, arguments);
                                handleNavigationChange();
                                return ret;
                            };
                        }
                        window.addEventListener('popstate', handleNavigationChange);
                        window.addEventListener('hashchange', handleNavigationChange);
                    } catch(e) {}

                    // Listen for video media events (playing / loadeddata / timeupdate) in capture phase
                    function handleVideoMediaEvent(e) {
                        const target = e ? e.target : null;
                        const isLaunchPage = location.href.indexOf('/play/launch/') !== -1 || !!window.__activePeerConnection;
                        if (target && target.tagName === 'VIDEO' && isLaunchPage && !notifiedStreamConnection) {
                            optimizeVideoElementLowLatency(target);
                            if ((target.currentTime > 0 || target.readyState >= 2) && !target.paused) {
                                notifiedStreamConnection = true;
                                reportActiveWebGame(location.href, null);
                                notify('onStreamConnected', 'video_active');
                            }
                        }
                    }
                    document.addEventListener('playing', handleVideoMediaEvent, true);
                    document.addEventListener('loadeddata', handleVideoMediaEvent, true);
                    document.addEventListener('canplay', handleVideoMediaEvent, true);
                    document.addEventListener('ended', function(e) {
                        const target = e ? e.target : null;
                        if (target && target.tagName === 'VIDEO' && notifiedStreamConnection) {
                            notifiedStreamConnection = false;
                            notify('onStreamDisconnected', 'video_ended');
                        }
                    }, true);

                    function hasPlayButtonOnPage() {
                        if (document.querySelector('a[href*="/play/launch/"], [class*="PlayButton" i], [data-testid*="PlayButton" i], [data-testid*="launch-button" i]')) {
                            return true;
                        }
                        const els = document.querySelectorAll('button, a[role="button"], [data-testid*="play" i], [data-testid*="launch" i], [data-testid*="primary" i]');
                        for (let i = 0; i < els.length; i++) {
                            const el = els[i];
                            const txt = ((el.innerText || el.textContent || '') + ' ' + (el.getAttribute('aria-label') || '') + ' ' + (el.getAttribute('data-testid') || '') + ' ' + (el.className || '')).trim().toLowerCase();
                            if (/\bplay\b/.test(txt) || txt.includes('play with cloud') || txt.includes('chơi ngay') || txt.includes('chơi trên đám mây') || txt.includes('playbutton') || txt.includes('launchgame')) {
                                return true;
                            }
                        }
                        return false;
                    }

                    function hasActionLoadingSpinner() {
                        return !!document.querySelector('[data-testid*="PlayButton" i] [role="progressbar"], [data-testid*="launch" i] [role="progressbar"], button[aria-busy="true"], [class*="PlayButton" i] [class*="spinner" i], [class*="ActionButtons" i] [role="progressbar"]');
                    }

                    function checkRegionLockDomState() {
                        // Never read document.body.innerText during active stream, on /launch/ page, when bypass is off, or on auth pages
                        if (notifiedStreamConnection || !document.body || !isActiveBypass() || location.href.indexOf('/launch/') !== -1) return;
                        const curHost = String(location.hostname || '').toLowerCase();
                        const curPath = String(location.pathname || '').toLowerCase();
                        if (curHost.indexOf('login.') !== -1 || curPath.indexOf('/auth') !== -1) return;
                        if (hasPlayButtonOnPage()) {
                            if (window.__lastUnlockSignal === 'UNLOCK_FAIL') {
                                window.__lastUnlockSignal = 'UNLOCK_OK';
                                notify('onRegionUnlockSignal', 'UNLOCK_OK');
                                if (window.CloudPlayBridge && window.CloudPlayBridge.dismissUnlockFailPrompt) {
                                    window.CloudPlayBridge.dismissUnlockFailPrompt();
                                }
                            }
                            return;
                        }
                        if (hasActionLoadingSpinner() || regionCheckCountForUrl >= 6) return;
                        regionCheckCountForUrl++;
                        const bodyText = (document.body.textContent || '').toLowerCase();
                        const hasRegionUnsupportedText =
                            bodyText.includes('unavailable in your region') ||
                            bodyText.includes('not available in your region') ||
                            bodyText.includes('isn\'t available in your region') ||
                            bodyText.includes('view supported regions') ||
                            bodyText.includes('không khả dụng tại khu vực') ||
                            bodyText.includes('xem các khu vực được hỗ trợ') ||
                            bodyText.includes('お住まいの地域では利用できません') ||
                            bodyText.includes('지역에서는 사용할 수 없습니다') ||
                            bodyText.includes('no está disponible en tu región') ||
                            bodyText.includes('não está disponível na sua região') ||
                            bodyText.includes('n\'est pas disponible dans votre région') ||
                            bodyText.includes('in ihrer region nicht verfügbar');
                        if (hasRegionUnsupportedText && !hasPlayButtonOnPage()) {
                            if (window.__lastUnlockSignal !== 'UNLOCK_FAIL') {
                                window.__lastUnlockSignal = 'UNLOCK_FAIL';
                                const uiHint = curHost === 'play.xbox.com' ? 'NEW_UI' : 'CLASSIC';
                                notify('onRegionUnlockSignal', 'UNLOCK_FAIL|DOM_REGION_TEXT|' + curHost + '|' + uiHint + '|AUTH=1');
                            }
                        }
                    }

                    function ensureFortniteMultiTouchClawCss() {
                        if (location.href.indexOf('/play/launch/') === -1) return;
                        if (document.getElementById('__cloudplay_fortnite_claw_css')) return;
                        try {
                            const style = document.createElement('style');
                            style.id = '__cloudplay_fortnite_claw_css';
                            // Chỉ áp dụng touch-action: none lên đúng thẻ video/canvas của luồng game đang phát,
                            // TUYỆT ĐỐI KHÔNG gắn lên [data-testid*="touch"] hay [data-testid*="media"] vì sẽ khóa bấm nút trên danh mục game!
                            style.textContent = 'video#stream-video, video[data-testid="stream-video"], #segmented-video video, #game-stream video, #game-stream canvas { touch-action: none !important; overscroll-behavior: none !important; user-select: none !important; -webkit-user-select: none !important; -webkit-touch-callout: none !important; -webkit-user-drag: none !important; -webkit-tap-highlight-color: transparent !important; }';
                            (document.head || document.documentElement).appendChild(style);
                        } catch(e) {}
                    }

                    function removeFortniteMultiTouchClawCss() {
                        try {
                            const el = document.getElementById('__cloudplay_fortnite_claw_css');
                            if (el) el.remove();
                            if (document.documentElement && !window.__isRecordingPerformanceMode) {
                                document.documentElement.style.touchAction = '';
                                document.documentElement.style.userSelect = '';
                                document.documentElement.style.webkitUserSelect = '';
                            }
                        } catch(e) {}
                    }

                    function tryAutoBypassFortniteControllerModal() {
                        if (!isFortniteSession() || location.href.indexOf('/launch/') === -1) return;
                        try {
                            const buttons = document.querySelectorAll('button, [role="button"]');
                            for (let i = 0; i < buttons.length; i++) {
                                const b = buttons[i];
                                const t = ((b.innerText || b.textContent || '') + ' ' + (b.getAttribute('aria-label') || '')).toLowerCase();
                                if (t.includes('continue anyway') || t.includes('tiếp tục') || t.includes('play with touch') || t.includes('chơi bằng cảm ứng')) {
                                    b.click();
                                    break;
                                }
                            }
                        } catch(e) {}
                    }

                    function optimizeVideoElementLowLatency(video) {
                        if (!video || video.__cpLowLatencyTuned) return;
                        video.__cpLowLatencyTuned = true;
                        try {
                            video.playsInline = true;
                            video.autoplay = true;
                            if ('disablePictureInPicture' in video) video.disablePictureInPicture = true;
                            if ('disableRemotePlayback' in video) video.disableRemotePlayback = true;
                            video.style.touchAction = 'none';
                            video.style.userSelect = 'none';
                            video.style.webkitUserSelect = 'none';
                            ensureFortniteMultiTouchClawCss();
                        } catch(e) {}
                    }

                    // Lightweight fallback check (2500ms) for edge cases where video mounts silently & region lock check
                    let lastCatalogScanAt = 0;
                    setInterval(function() {
                        if (document.hidden || window.__appInBackground) return;
                        handleNavigationChange();
                        if (!notifiedStreamConnection && regionCheckCountForUrl < 4) {
                            checkRegionLockDomState();
                        }
                        const isLaunchPage = location.href.indexOf('/play/launch/') !== -1 || !!window.__activePeerConnection;
                        if (isLaunchPage) {
                            ensureFortniteMultiTouchClawCss();
                            const video = findActiveStreamVideo();
                            if (video) {
                                optimizeVideoElementLowLatency(video);
                                if (!notifiedStreamConnection) {
                                    tryAutoBypassFortniteControllerModal();
                                    if (video.videoWidth > 0 && video.currentTime > 0.25 && !video.paused) {
                                        notifiedStreamConnection = true;
                                        reportActiveWebGame(location.href, null);
                                        notify('onStreamConnected', 'video_active');
                                    }
                                }
                                // Fallback telemetry chỉ kích hoạt khi vòng lặp WebRTC getStats() chính không hoạt động (quá 5.5s chưa có mẫu)
                                const nowMs = Date.now();
                                if (video.videoWidth > 0 && !video.paused && !window.__activeStatsIntervalId && (nowMs - (window.__lastTelemetrySentAt || 0) > 5500)) {
                                    try {
                                        let vFps = 0;
                                        let vDropped = 0;
                                        if (typeof video.getVideoPlaybackQuality === 'function') {
                                            const q = video.getVideoPlaybackQuality();
                                            if (q && q.totalVideoFrames > 0) {
                                                if (video.__fbLastFrames > 0 && video.__fbLastTs > 0) {
                                                    const dt = (nowMs - video.__fbLastTs) / 1000;
                                                    const deltaFrames = q.totalVideoFrames - video.__fbLastFrames;
                                                    if (dt > 0 && deltaFrames > 0) {
                                                        vFps = Math.min(120, Math.round(deltaFrames / dt));
                                                    }
                                                }
                                                video.__fbLastFrames = q.totalVideoFrames;
                                                video.__fbLastTs = nowMs;
                                                vDropped = q.droppedVideoFrames || 0;
                                            }
                                        }
                                        window.__lastTelemetrySentAt = nowMs;
                                        notify('onStreamTelemetry', JSON.stringify({
                                            hasStatsSample: false,
                                            fps: vFps,
                                            bitrateMbps: 0.0,
                                            decodeTimeMs: 0.0,
                                            rttMs: 0,
                                            jitterMs: 0,
                                            packetsLostPercent: 0.0,
                                            framesDropped: vDropped,
                                            framesDecoded: 0,
                                            freezeCount: 0,
                                            totalFreezesDurationSec: 0.0,
                                            jitterBufferDelayMs: 0.0
                                        }));
                                    } catch (e) {}
                                }
                            } else if (!notifiedStreamConnection) {
                                tryAutoBypassFortniteControllerModal();
                            }
                        } else {
                            removeFortniteMultiTouchClawCss();
                            const nowCatalogMs = Date.now();
                            if (nowCatalogMs - lastCatalogScanAt >= 6000) {
                                lastCatalogScanAt = nowCatalogMs;
                                scanVisibleCatalogGameCards();
                            }
                        }
                    }, 2500);

                    let exitPreviewWatcherId = null;

                    function findExitPreviewFeedbackDialog(allowGenericDuringArmed) {
                        const dialogs = document.querySelectorAll('[role="dialog"], [aria-modal="true"]');
                        let genericCandidate = null;
                        for (let d = 0; d < dialogs.length; d++) {
                            const dlg = dialogs[d];
                            const r = dlg.getBoundingClientRect ? dlg.getBoundingClientRect() : null;
                            if (r && (r.width < 40 || r.height < 40)) continue;
                            const dTxt = (dlg.textContent || '').toLowerCase();
                            // Loại trừ tuyệt đối bảng menu Tài khoản (Profile menu) và hộp thoại đăng nhập
                            const isExcludedDrawer = dTxt.includes('sign out') ||
                                dTxt.includes('đăng xuất') ||
                                dTxt.includes('exit preview') ||
                                dTxt.includes('thoát khỏi chế độ xem trước') ||
                                dTxt.includes('thoat khoi che do xem truoc') ||
                                dTxt.includes('leave preview') ||
                                dTxt.includes('accessories & remote play') ||
                                dTxt.includes('phụ kiện & chơi từ xa') ||
                                dTxt.includes('my profile') ||
                                dTxt.includes('hồ sơ của tôi') ||
                                dTxt.includes('switch account') ||
                                dTxt.includes('chuyển tài khoản') ||
                                dTxt.includes('enter password') ||
                                dTxt.includes('nhập mật khẩu');
                            if (isExcludedDrawer) continue;

                            const hasTextarea = !!dlg.querySelector('textarea');
                            const hasFeedbackText = dTxt.includes('give feedback') ||
                                dTxt.includes('gửi phản hồi') ||
                                dTxt.includes('what could we do better') ||
                                dTxt.includes('làm gì tốt hơn');
                            const hasCancelAndSubmit = (dTxt.includes('cancel') || dTxt.includes('hủy') || dTxt.includes('huỷ')) &&
                                (dTxt.includes('submit') || dTxt.includes('gửi') || dTxt.includes('nộp'));
                            if (hasFeedbackText && (hasTextarea || hasCancelAndSubmit)) {
                                return dlg;
                            }

                            if (allowGenericDuringArmed && !genericCandidate) {
                                const btns = dlg.querySelectorAll('button, [role="button"]');
                                for (let bi = 0; bi < btns.length; bi++) {
                                    const bTxt = ((btns[bi].innerText || btns[bi].textContent || '').trim()).toLowerCase();
                                    const bAria = (btns[bi].getAttribute('aria-label') || '').toLowerCase();
                                    if (bTxt === 'close' || bTxt === 'đóng' || bTxt === 'cancel' || bTxt === 'hủy' || bTxt === 'huỷ' ||
                                        bTxt === 'skip' || bTxt === 'bỏ qua' || bTxt === '✕' || bTxt === '×' ||
                                        bAria.includes('close') || bAria.includes('đóng') || bAria === 'cancel' || bAria === 'hủy') {
                                        genericCandidate = dlg;
                                        break;
                                    }
                                }
                            }
                        }
                        return genericCandidate;
                    }

                    function getBestExitPreviewGamePayload() {
                        try {
                            const cur = location.href || '';
                            if (cur.indexOf('/products/') !== -1 || cur.indexOf('/play/games/') !== -1 || cur.indexOf('/games/') !== -1 || cur.indexOf('/launch/') !== -1) {
                                rememberActiveGameUrlAndTitle(cur, document.title);
                            }
                            const h1 = document.querySelector('h1');
                            const domTitle = (h1 && h1.textContent) ? h1.textContent.trim() : '';
                            if (domTitle && domTitle.length >= 2) {
                                rememberActiveGameUrlAndTitle('', domTitle);
                            }
                        } catch (e) {}
                        const savedUrl = window.__cpLastActiveGameUrl || '';
                        const savedTitle = window.__cpLastActiveGameTitle || '';
                        return savedUrl + '||' + savedTitle;
                    }

                    function commitExitPreviewNow() {
                        if (!window.__autoExitPreviewEnabled || isGameplayStreamActiveNow()) return;
                        if (window.__cpExitPreviewStage === 'COMMITTED') return;
                        window.__cpExitPreviewStage = 'COMMITTED';
                        if (exitPreviewWatcherId) {
                            clearInterval(exitPreviewWatcherId);
                            exitPreviewWatcherId = null;
                        }
                        if (window.__cpEmitExitPreviewCkMeta) window.__cpEmitExitPreviewCkMeta('AFTER');
                        try {
                            const h = String(location.hostname || '').toLowerCase();
                            if (h === 'play.xbox.com') {
                                window.stop();
                            }
                        } catch (e) {}
                        notify('onRegionUnlockSignal', 'EXIT_PREVIEW_COMMIT|' + getBestExitPreviewGamePayload());
                    }

                    function startExitPreviewOptOutPhase() {
                        if (!window.__autoExitPreviewEnabled || isGameplayStreamActiveNow()) return;
                        if (window.__cpExitPreviewStage === 'OPTING_OUT' || window.__cpExitPreviewStage === 'COMMITTED') return;
                        window.__cpExitPreviewStage = 'OPTING_OUT';
                        window.__cpExitPreviewOptOutStartedAt = Date.now();
                        window.__cpExitPreviewStartHref = location.href;
                        window.__cpExitPreviewSawSpinner = false;
                        window.__cpExitPreviewInFlightFetches = 0;
                        window.__cpExitPreviewCompletedFetches = 0;
                        window.__cpExitPreviewLastFetchDoneAt = Date.now();
                        window.__cpExitPreviewNavToClassic = false;
                        window.__cpExitPreviewObserveUntil = Date.now() + 15000;
                        notify('onRegionUnlockSignal', 'EXIT_PREVIEW_OPT_OUT_STARTED|' + getBestExitPreviewGamePayload());
                    }

                    function armExitPreviewModalWatcher() {
                        if (!window.__autoExitPreviewEnabled || isGameplayStreamActiveNow()) return;
                        if (window.__cpExitPreviewStage !== 'IDLE') return;
                        window.__cpExitPreviewStage = 'MODAL_OPENING';
                        window.__cpExitPreviewArmedAt = Date.now();
                        window.__cpExitPreviewInFlightFetches = 0;
                        window.__cpExitPreviewCompletedFetches = 0;
                        window.__cpExitPreviewLastFetchDoneAt = Date.now();
                        window.__cpExitPreviewNetLogCount = 0;
                        window.__cpExitPreviewNavToClassic = false;
                        window.__cpExitPreviewObserveUntil = Date.now() + 15000;
                        if (window.__cpEmitExitPreviewCkMeta) window.__cpEmitExitPreviewCkMeta('BEFORE');
                        notify('onRegionUnlockSignal', 'EXIT_PREVIEW_ARMED|' + getBestExitPreviewGamePayload());
                        ensureExitPreviewWatcher();
                    }

                    function ensureExitPreviewWatcher() {
                        if (exitPreviewWatcherId) clearInterval(exitPreviewWatcherId);
                        let modalFoundAt = 0;
                        let autoClickedCancel = false;
                        let dlgProbed = false;
                        exitPreviewWatcherId = setInterval(function() {
                            try {
                                if (!window.__autoExitPreviewEnabled || isGameplayStreamActiveNow()) {
                                    window.__cpExitPreviewStage = 'IDLE';
                                    clearInterval(exitPreviewWatcherId);
                                    exitPreviewWatcherId = null;
                                    return;
                                }
                                const stage = window.__cpExitPreviewStage;
                                if (stage !== 'MODAL_OPENING' && stage !== 'OPTING_OUT') {
                                    clearInterval(exitPreviewWatcherId);
                                    exitPreviewWatcherId = null;
                                    return;
                                }
                                const now = Date.now();
                                if (now - (window.__cpExitPreviewArmedAt || now) > 25000) {
                                    window.__cpExitPreviewStage = 'IDLE';
                                    clearInterval(exitPreviewWatcherId);
                                    exitPreviewWatcherId = null;
                                    return;
                                }

                                // 1. Chặn bàn phím ảo tự bật lên che nút Hủy/Cancel trong hộp thoại phản hồi
                                const activeEl = document.activeElement;
                                if (activeEl && (activeEl.tagName === 'TEXTAREA' || activeEl.tagName === 'INPUT')) {
                                    try { activeEl.blur(); } catch (e) {}
                                }

                                const feedbackDialog = findExitPreviewFeedbackDialog(stage === 'MODAL_OPENING');

                                if (stage === 'MODAL_OPENING') {
                                    if (!feedbackDialog && !dlgProbed && (now - (window.__cpExitPreviewArmedAt || now) >= 1200)) {
                                        dlgProbed = true;
                                        try {
                                            const dlgs = document.querySelectorAll('[role="dialog"], [aria-modal="true"]');
                                            const dlgSummary = [];
                                            for (let di = 0; di < dlgs.length && dlgSummary.length < 3; di++) {
                                                const el = dlgs[di];
                                                const r = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                                                if (r && (r.width < 40 || r.height < 40)) continue;
                                                const bLabels = [];
                                                const bNodes = el.querySelectorAll('button, [role="button"]');
                                                for (let bi = 0; bi < bNodes.length && bLabels.length < 5; bi++) {
                                                    const lbl = ((bNodes[bi].innerText || bNodes[bi].textContent || bNodes[bi].getAttribute('aria-label') || '').trim()).replace(/[\r\n|;]+/g, ' ').slice(0, 24);
                                                    if (lbl) bLabels.push(lbl);
                                                }
                                                dlgSummary.push('dlg' + di + '(ta=' + (el.querySelector('textarea') ? 1 : 0) + ',btns=' + bLabels.join('/') + ')');
                                            }
                                            const iframes = document.querySelectorAll('iframe');
                                            const ifHosts = [];
                                            for (let ii = 0; ii < iframes.length && ifHosts.length < 4; ii++) {
                                                const src = iframes[ii].getAttribute('src') || '';
                                                if (!src) continue;
                                                try {
                                                    const iu = new URL(src, location.href);
                                                    ifHosts.push((iu.host || '') + (iu.pathname || '/').slice(0, 32));
                                                } catch (ie) {}
                                            }
                                            notify('onRegionUnlockSignal', 'EXIT_PREVIEW_DLG_PROBE|dlgs=[' + dlgSummary.join(',') + '] iframes=[' + ifHosts.join(',') + ']');
                                        } catch (pErr) {}
                                    }
                                    if (feedbackDialog) {
                                        if (modalFoundAt === 0) modalFoundAt = now;
                                        const foundElapsed = now - modalFoundAt;
                                        if (!autoClickedCancel && foundElapsed >= 280) {
                                            const btns = feedbackDialog.querySelectorAll('button, [role="button"]');
                                            let cancelBtn = null;
                                            let closeBtn = null;
                                            for (let b = 0; b < btns.length; b++) {
                                                const btn = btns[b];
                                                const bTxt = ((btn.innerText || btn.textContent || '').trim()).toLowerCase();
                                                const bAria = (btn.getAttribute('aria-label') || '').toLowerCase();
                                                if (bTxt === 'cancel' || bTxt === 'hủy' || bTxt === 'huỷ' || bTxt === 'skip' || bTxt === 'bỏ qua' ||
                                                    bAria === 'cancel' || bAria === 'hủy' || bAria === 'skip') {
                                                    cancelBtn = btn;
                                                    break;
                                                }
                                                if (bTxt === 'close' || bTxt === 'đóng' || bTxt === '✕' || bTxt === '×' ||
                                                    bAria.includes('close') || bAria.includes('đóng')) {
                                                    closeBtn = btn;
                                                }
                                            }
                                            // Nếu có nút Cancel/Hủy thì bấm ngay; nếu chỉ thấy nút Close của khung OCV đang tải thì đợi 1.8s cho OCV gắn handler xong rồi bấm Close
                                            const targetBtn = cancelBtn || (foundElapsed >= 1800 ? closeBtn : null);
                                            if (targetBtn) {
                                                autoClickedCancel = true;
                                                startExitPreviewOptOutPhase();
                                                targetBtn.click();
                                                return;
                                            }
                                        }
                                    } else if (modalFoundAt > 0) {
                                        startExitPreviewOptOutPhase();
                                    }
                                    return;
                                }

                                if (stage === 'OPTING_OUT') {
                                    const optElapsed = now - (window.__cpExitPreviewOptOutStartedAt || now);
                                    if (optElapsed < 350) return;

                                    const curHost = String(location.hostname || '').toLowerCase();
                                    const curPath = String(location.pathname || '').toLowerCase();
                                    if ((curHost === 'www.xbox.com' || curHost === 'xbox.com') && curPath.indexOf('/migrate') === -1) {
                                        window.__cpExitPreviewNavToClassic = true;
                                    }

                                    const quietMs = now - (window.__cpExitPreviewLastFetchDoneAt || window.__cpExitPreviewOptOutStartedAt || now);
                                    const realNavAndIdleReady = !feedbackDialog &&
                                        window.__cpExitPreviewNavToClassic &&
                                        window.__cpExitPreviewInFlightFetches === 0 &&
                                        quietMs >= 350;
                                    const hardPhase2Deadline = !feedbackDialog && optElapsed >= 5000;

                                    if (realNavAndIdleReady || hardPhase2Deadline) {
                                        commitExitPreviewNow();
                                    }
                                }
                            } catch (wErr) {}
                        }, 100);
                    }

                    function isGameplayStreamActiveNow() {
                        return !!(notifiedStreamConnection || window.__activePeerConnection || (location.pathname && location.pathname.indexOf('/launch/') !== -1));
                    }

                    // Chỉ tự động phát hiện hộp thoại phản hồi khi người dùng BẬT tự động chuyển & chọn Giao diện cũ
                    setInterval(function() {
                        try {
                            if (document.hidden || window.__appInBackground) return;
                            if (!window.__autoExitPreviewEnabled) return;
                            if (isGameplayStreamActiveNow()) return;
                            if (location.hostname !== 'play.xbox.com') return;
                            if (window.__cpExitPreviewStage === 'IDLE') {
                                const dlg = findExitPreviewFeedbackDialog(false);
                                if (dlg) {
                                    armExitPreviewModalWatcher();
                                }
                            }
                        } catch (e) {}
                    }, 650);

                    window.__prepareSwitchToClassicUi = function(targetClassicUrl) {
                        if (isGameplayStreamActiveNow()) return;
                        try {
                            const applyClassicStorageFlags = function(store) {
                                if (!store) return;
                                const keysToRemove = [];
                                for (let i = 0; i < store.length; i++) {
                                    const k = store.key(i) || '';
                                    const kl = k.toLowerCase();
                                    if (kl.indexOf('migrate') !== -1 || kl.indexOf('takahashi') !== -1 || kl.indexOf('xcloud_preview_optout') !== -1) {
                                        keysToRemove.push(k);
                                    }
                                }
                                for (let j = 0; j < keysToRemove.length; j++) {
                                    try { store.removeItem(keysToRemove[j]); } catch (e) {}
                                }
                            };
                            applyClassicStorageFlags(window.localStorage);
                            applyClassicStorageFlags(window.sessionStorage);
                        } catch (e) {}
                        if (targetClassicUrl && typeof targetClassicUrl === 'string') {
                            try {
                                location.replace(targetClassicUrl);
                            } catch (e) {
                                location.href = targetClassicUrl;
                            }
                        }
                    };

                    // Điều hướng nội bộ trong SPA của Giao diện cũ (www.xbox.com/play) để mở trang chi tiết game
                    // mà KHÔNG gửi HTTP GET lạnh tới /play/games/... (vốn dễ bị máy chủ Xbox 302 ngược sang play.xbox.com)
                    window.__cpOpenClassicGameSpa = function(targetPath, productId) {
                        try {
                            if (isGameplayStreamActiveNow()) return 'SKIP_STREAM';
                            const h = String(location.hostname || '').toLowerCase();
                            if (h !== 'www.xbox.com' && h !== 'xbox.com') return 'SKIP_HOST:' + h;
                            const rawPath = String(targetPath || '').trim();
                            if (!rawPath || rawPath.charAt(0) !== '/') return 'SKIP_PATH';
                            const pid = String(productId || '').trim().toUpperCase();
                            const curPath = String(location.pathname || '/');
                            if (pid && curPath.toUpperCase().indexOf('/' + pid) !== -1) {
                                window.__cpLastSpaNavResult = 'ALREADY_ON_GAME:' + curPath;
                                return 'ALREADY_ON_GAME';
                            }
                            const liveLocMatch = curPath.match(/^\/([a-z]{2}-[a-z]{2})\//i);
                            const liveLoc = liveLocMatch ? liveLocMatch[1] : '';
                            let localizedPath = rawPath;
                            if (liveLoc) {
                                if (/^\/[a-z]{2}-[a-z]{2}\//i.test(localizedPath)) {
                                    localizedPath = '/' + liveLoc + localizedPath.replace(/^\/[a-z]{2}-[a-z]{2}/i, '');
                                } else if (localizedPath.toLowerCase().indexOf('/play/') === 0) {
                                    localizedPath = '/' + liveLoc + localizedPath;
                                }
                            }
                            if (window.__cpSpaNavTimer) {
                                clearTimeout(window.__cpSpaNavTimer);
                                window.__cpSpaNavTimer = null;
                            }
                            window.__cpLastSpaNavResult = 'PENDING:' + localizedPath;
                            const tryNavigate = function(attempt) {
                                try {
                                    if (isGameplayStreamActiveNow()) {
                                        window.__cpLastSpaNavResult = 'ABORT_STREAM';
                                        return;
                                    }
                                    const ch = String(location.hostname || '').toLowerCase();
                                    if (ch !== 'www.xbox.com' && ch !== 'xbox.com') {
                                        window.__cpLastSpaNavResult = 'ABORT_HOST:' + ch;
                                        return;
                                    }
                                    const cp = String(location.pathname || '/');
                                    if (pid && cp.toUpperCase().indexOf('/' + pid) !== -1) {
                                        window.__cpLastSpaNavResult = 'ALREADY_ON_GAME:' + cp;
                                        return;
                                    }
                                    if (pid) {
                                        const anchors = document.querySelectorAll('a[href]');
                                        for (let i = 0; i < anchors.length; i++) {
                                            const href = String(anchors[i].getAttribute('href') || '');
                                            const upHref = href.toUpperCase();
                                            if (upHref.indexOf('/PLAY/GAMES/') !== -1 && upHref.indexOf(pid) !== -1) {
                                                anchors[i].click();
                                                window.__cpLastSpaNavResult = 'DOM_CLICK:' + localizedPath + ':att=' + attempt;
                                                return;
                                            }
                                        }
                                    }
                                    const hasAppShell = !!document.querySelector('main, #PageContent, a[href*="/play/games/"], [role="main"]');
                                    if (!hasAppShell && attempt < 8) {
                                        window.__cpSpaNavTimer = setTimeout(function() { tryNavigate(attempt + 1); }, 350);
                                        return;
                                    }
                                    window.history.pushState(window.history.state || {}, '', localizedPath);
                                    try {
                                        window.dispatchEvent(new PopStateEvent('popstate', { state: window.history.state }));
                                    } catch (pe) {
                                        const ev = document.createEvent('Event');
                                        ev.initEvent('popstate', true, true);
                                        window.dispatchEvent(ev);
                                    }
                                    window.__cpLastSpaNavResult = 'PUSH_STATE:' + localizedPath + ':att=' + attempt;
                                } catch (navErr) {
                                    window.__cpLastSpaNavResult = 'ERR:' + localizedPath;
                                }
                            };
                            tryNavigate(0);
                            return 'SCHEDULED:' + localizedPath;
                        } catch (e) {
                            return 'ERR';
                        }
                    };

                    function checkTargetForExitPreviewRow(target) {
                        if (!target || isGameplayStreamActiveNow() || location.hostname !== 'play.xbox.com') return false;
                        // Chỉ kiểm tra tối đa 4 cấp cha và độ dài chữ <= 65 ký tự để không bao giờ bắt nhầm khung menu Tài khoản lớn
                        let node = target;
                        for (let depth = 0; node && node !== document.body && depth < 4; depth++, node = node.parentElement) {
                            const txt = ((node.textContent || '') + ' ' + ((node.getAttribute && node.getAttribute('aria-label')) || '')).trim().toLowerCase();
                            if (txt.length >= 6 && txt.length <= 65) {
                                if (txt.includes('sign out') || txt.includes('đăng xuất') || txt.includes('settings') || txt.includes('cài đặt')) {
                                    continue;
                                }
                                if (txt.includes('exit preview') ||
                                    txt.includes('leave preview') ||
                                    txt.includes('thoát khỏi chế độ xem trước') ||
                                    txt.includes('thoat khoi che do xem truoc') ||
                                    txt.includes('thoát chế độ xem trước') ||
                                    txt.includes('thoát xem trước') ||
                                    txt.includes('thoat xem truoc') ||
                                    txt.includes('rời khỏi bản xem trước') ||
                                    txt.includes('rời bản xem trước')) {
                                    return true;
                                }
                            }
                        }
                        return false;
                    }

                    function emitManualExitPreviewObservation() {
                        const nowMs = Date.now();
                        if (nowMs - (window.__cpLastManualExitEmitAt || 0) < 800) return;
                        window.__cpLastManualExitEmitAt = nowMs;
                        window.__cpExitPreviewNetLogCount = 0;
                        window.__cpExitPreviewObserveUntil = nowMs + 15000;
                        if (window.__cpEmitExitPreviewCkMeta) window.__cpEmitExitPreviewCkMeta('BEFORE');
                        notify('onRegionUnlockSignal', 'EXIT_PREVIEW_MANUAL_CLICK|' + getBestExitPreviewGamePayload());
                    }

                    document.addEventListener('pointerdown', function(e) {
                        if (isGameplayStreamActiveNow()) return;
                        const target = e.target;
                        if (checkTargetForExitPreviewRow(target)) {
                            if (window.__autoExitPreviewEnabled) {
                                armExitPreviewModalWatcher();
                            } else {
                                emitManualExitPreviewObservation();
                            }
                        }
                    }, true);

                    document.addEventListener('click', function(e) {
                        if (isGameplayStreamActiveNow()) return;
                        const target = e.target;
                        if (target) {
                            if (location.hostname === 'play.xbox.com') {
                                if (checkTargetForExitPreviewRow(target)) {
                                    if (window.__autoExitPreviewEnabled) {
                                        armExitPreviewModalWatcher();
                                    } else {
                                        emitManualExitPreviewObservation();
                                    }
                                } else if (window.__autoExitPreviewEnabled && window.__cpExitPreviewStage === 'MODAL_OPENING') {
                                    const dlgBtn = target.closest('[role="dialog"] button, [aria-modal="true"] button, button, [role="button"]');
                                    if (dlgBtn && findExitPreviewFeedbackDialog()) {
                                        const bTxt = ((dlgBtn.textContent || '').trim()).toLowerCase();
                                        const bAria = (dlgBtn.getAttribute('aria-label') || '').toLowerCase();
                                        if (bTxt === 'cancel' || bTxt === 'hủy' || bTxt === 'huỷ' || bTxt === 'submit' || bTxt === 'nộp' || bAria.includes('close') || bAria.includes('đóng') || bTxt === '✕' || bTxt === '×') {
                                            startExitPreviewOptOutPhase();
                                        }
                                    }
                                }
                            }

                            const gameLink = target.closest('a[href*="/play/games/"], a[href*="/play/launch/"], a[href*="/products/"]');
                            if (gameLink && gameLink.href) {
                                reportActiveWebGame(gameLink.href, gameLink);
                            }
                            const btn = target.closest('button, a');
                            if (btn) {
                                const txt = (btn.textContent || btn.getAttribute('aria-label') || '').toLowerCase();
                                const testId = (btn.getAttribute('data-testid') || '').toLowerCase();
                                if (txt.includes('play') || txt.includes('chơi') || testId.includes('play') || testId.includes('launch')) {
                                    notifiedStreamConnection = false;
                                    reportActiveWebGame( (gameLink && gameLink.href) ? gameLink.href : location.href, gameLink || btn );
                                    notify('onGameLaunchInitiated', document.title || 'Xbox Game');
                                }
                            }
                        }
                    }, true);

                    // ==========================================
                    // 6. Synthetic Gamepad Hook & Anti-AFK (Ultra-Low-Latency Direct Bridge + Fortnite Native Touch Coexistence)
                    // ==========================================
                    const nowTs = () => (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
                    let virtualGamepadActive = !!window.__virtualGamepadEnabled;
                    let gamepadConnectedDispatched = false;
                    let lastRumbleBridgeAt = 0;
                    window.__hasPhysicalGamepadConnected = false;

                    const virtualVibrationActuator = {
                        type: "dual-rumble",
                        playEffect: function(type, params) {
                            try {
                                if (window.__deviceThermalThrottled || window.__appInBackground || (window.__hasPhysicalGamepadConnected && !window.__virtualGamepadEnabled)) {
                                    return Promise.resolve("complete");
                                }
                                const p = params || {};
                                const dur = Math.max(0, Math.min(500, Math.round(Number(p.duration) || 0)));
                                const strong = Math.max(0, Math.min(1, Number(p.strongMagnitude) || 0));
                                const weak = Math.max(0, Math.min(1, Number(p.weakMagnitude) || 0));
                                if (dur <= 10 || (strong < 0.04 && weak < 0.04)) {
                                    return Promise.resolve("complete");
                                }
                                const nowMs = Date.now();
                                if (nowMs - lastRumbleBridgeAt >= 65) {
                                    lastRumbleBridgeAt = nowMs;
                                    if (window.CloudPlayBridge && typeof window.CloudPlayBridge.onGameRumble === 'function') {
                                        window.CloudPlayBridge.onGameRumble(dur, strong, weak);
                                    }
                                }
                            } catch (e) {}
                            return Promise.resolve("complete");
                        },
                        reset: function() {
                            try {
                                if ((!window.__hasPhysicalGamepadConnected || window.__virtualGamepadEnabled) && window.CloudPlayBridge && typeof window.CloudPlayBridge.onGameRumble === 'function') {
                                    window.CloudPlayBridge.onGameRumble(0, 0, 0);
                                }
                            } catch (e) {}
                            return Promise.resolve("complete");
                        }
                    };

                    const virtualGamepadState = {
                        id: "Xbox 360 Controller (XInput STANDARD GAMEPAD)",
                        index: 0,
                        connected: !!window.__virtualGamepadEnabled,
                        timestamp: nowTs(),
                        mapping: "standard",
                        axes: [0, 0, 0, 0],
                        buttons: Array.from({ length: 17 }, () => ({ pressed: false, touched: false, value: 0 })),
                        vibrationActuator: virtualVibrationActuator
                    };

                    function ensureGamepadConnectedEvent() {
                        virtualGamepadActive = true;
                        virtualGamepadState.connected = true;
                        if (!gamepadConnectedDispatched) {
                            gamepadConnectedDispatched = true;
                            try {
                                const evt = new Event('gamepadconnected');
                                evt.gamepad = virtualGamepadState;
                                window.dispatchEvent(evt);
                            } catch (e) {}
                        }
                    }

                    let gyroInputState = { active: false, rightStick: true, x: 0, y: 0, holdLtOnly: false, timestamp: 0 };

                    window.__setVirtualGamepadEnabled = function(enabled) {
                        const isEn = !!enabled;
                        window.__virtualGamepadEnabled = isEn;
                        if (isEn) {
                            ensureGamepadConnectedEvent();
                        } else if (gyroInputState && gyroInputState.active && !window.__hasPhysicalGamepadConnected) {
                            // Giữ tay cầm giả lập đang mở khi người dùng bật gyro mà không cắm tay cầm vật lý
                            for (let i = 0; i < 4; i++) virtualGamepadState.axes[i] = 0;
                            for (let b = 0; b < 17; b++) {
                                virtualGamepadState.buttons[b].pressed = false;
                                virtualGamepadState.buttons[b].touched = false;
                                virtualGamepadState.buttons[b].value = 0;
                            }
                            virtualGamepadState.timestamp = nowTs();
                        } else {
                            // Disconnect synthetic gamepad so Fortnite Native Epic Touch Controls activate cleanly without controller conflict
                            virtualGamepadActive = false;
                            virtualGamepadState.connected = false;
                            for (let i = 0; i < 4; i++) virtualGamepadState.axes[i] = 0;
                            for (let b = 0; b < 17; b++) {
                                virtualGamepadState.buttons[b].pressed = false;
                                virtualGamepadState.buttons[b].touched = false;
                                virtualGamepadState.buttons[b].value = 0;
                            }
                            virtualGamepadState.timestamp = nowTs();
                            if (gamepadConnectedDispatched) {
                                gamepadConnectedDispatched = false;
                                try {
                                    const evt = new Event('gamepaddisconnected');
                                    evt.gamepad = virtualGamepadState;
                                    window.dispatchEvent(evt);
                                } catch (e) {}
                            }
                        }
                    };

                    let virtViewDownAt = 0;
                    let virtShortcutLatched = {};

                    function checkComboShortcutMatch(btnIdx) {
                        const cfg = window.__physControllerConfig;
                        if (!cfg || !cfg.shortcutsEnabled || btnIdx === 8 || btnIdx < 0) return null;
                        if (btnIdx === cfg.shortcutStatsBtn) return "TOGGLE_STATS";
                        if (btnIdx === cfg.shortcutVpadBtn) return "TOGGLE_VPAD";
                        if (btnIdx === cfg.shortcutRecBtn) return "TOGGLE_REC";
                        return null;
                    }

                    window.__cpBtn = function(idx, pressed, analogVal) {
                        if (idx >= 0 && idx < 17) {
                            ensureGamepadConnectedEvent();
                            const v = (typeof analogVal === 'number') ? Math.max(0, Math.min(1, analogVal)) : (pressed ? 1.0 : 0.0);
                            const isPressed = pressed || v > 0.12;
                            if (idx === 8) {
                                if (isPressed && virtViewDownAt === 0) {
                                    virtViewDownAt = Date.now();
                                } else if (!isPressed) {
                                    virtViewDownAt = 0;
                                    virtShortcutLatched = {};
                                }
                            } else if (virtViewDownAt > 0 && (Date.now() - virtViewDownAt >= 400)) {
                                const act = checkComboShortcutMatch(idx);
                                if (act) {
                                    if (isPressed) {
                                        if (!virtShortcutLatched[idx]) {
                                            virtShortcutLatched[idx] = true;
                                            if (window.CloudPlayBridge && typeof window.CloudPlayBridge.onControllerShortcut === 'function') {
                                                window.CloudPlayBridge.onControllerShortcut(act);
                                            }
                                        }
                                        virtualGamepadState.buttons[idx].pressed = false;
                                        virtualGamepadState.buttons[idx].touched = false;
                                        virtualGamepadState.buttons[idx].value = 0;
                                        virtualGamepadState.timestamp = nowTs();
                                        return;
                                    } else {
                                        virtShortcutLatched[idx] = false;
                                    }
                                }
                            }
                            virtualGamepadState.buttons[idx].pressed = isPressed;
                            virtualGamepadState.buttons[idx].touched = isPressed || v > 0.01;
                            virtualGamepadState.buttons[idx].value = v;
                            virtualGamepadState.timestamp = nowTs();
                        }
                    };

                    window.__cpStick = function(xAxis, xVal, yAxis, yVal) {
                        ensureGamepadConnectedEvent();
                        if (xAxis >= 0 && xAxis < 4) virtualGamepadState.axes[xAxis] = Math.max(-1, Math.min(1, xVal));
                        if (yAxis >= 0 && yAxis < 4) virtualGamepadState.axes[yAxis] = Math.max(-1, Math.min(1, yVal));
                        virtualGamepadState.timestamp = nowTs();
                    };

                    window.__cpGyro = function(rightStick, xVal, yVal, holdLtOnly) {
                        const ts = nowTs();
                        gyroInputState.active = true;
                        gyroInputState.rightStick = !!rightStick;
                        gyroInputState.x = Math.max(-1, Math.min(1, Number(xVal) || 0));
                        gyroInputState.y = Math.max(-1, Math.min(1, Number(yVal) || 0));
                        gyroInputState.holdLtOnly = !!holdLtOnly;
                        gyroInputState.timestamp = ts;
                        if (!window.__hasPhysicalGamepadConnected && (Math.abs(gyroInputState.x) > 0.005 || Math.abs(gyroInputState.y) > 0.005)) {
                            ensureGamepadConnectedEvent();
                        }
                        virtualGamepadState.timestamp = ts;
                    };

                    window.__cpGyroClear = function() {
                        const ts = nowTs();
                        const wasActive = gyroInputState.active;
                        gyroInputState.active = false;
                        gyroInputState.x = 0;
                        gyroInputState.y = 0;
                        gyroInputState.timestamp = ts;
                        virtualGamepadState.timestamp = ts;
                        if (wasActive && !window.__virtualGamepadEnabled && !window.__hasPhysicalGamepadConnected && virtualGamepadState.connected) {
                            window.__setVirtualGamepadEnabled(false);
                        }
                    };

                    const pooledGyroAxes = [0, 0, 0, 0];
                    function mixGyroIntoAxesAndButtons(axesArr, buttonsArr) {
                        if (!gyroInputState.active) return axesArr;
                        if (gyroInputState.rightStick && (nowTs() - (gyroInputState.timestamp || 0)) > 160) {
                            return axesArr;
                        }
                        if (gyroInputState.holdLtOnly) {
                            const ltBtn = buttonsArr && buttonsArr[6];
                            const ltPressed = !!(ltBtn && (ltBtn.pressed || (ltBtn.value || 0) > 0.15));
                            if (!ltPressed) return axesArr;
                        }
                        const gx = gyroInputState.x || 0;
                        const gy = gyroInputState.y || 0;
                        if (Math.abs(gx) < 0.001 && Math.abs(gy) < 0.001) return axesArr;
                        pooledGyroAxes[0] = axesArr[0] || 0;
                        pooledGyroAxes[1] = axesArr[1] || 0;
                        pooledGyroAxes[2] = axesArr[2] || 0;
                        pooledGyroAxes[3] = axesArr[3] || 0;
                        if (gyroInputState.rightStick) {
                            pooledGyroAxes[2] = Math.max(-1, Math.min(1, pooledGyroAxes[2] + gx));
                            pooledGyroAxes[3] = Math.max(-1, Math.min(1, pooledGyroAxes[3] + gy));
                        } else {
                            pooledGyroAxes[0] = Math.max(-1, Math.min(1, pooledGyroAxes[0] + gx));
                            pooledGyroAxes[1] = Math.max(-1, Math.min(1, pooledGyroAxes[1] + gy));
                        }
                        return pooledGyroAxes;
                    }

                    const customKeySlots = new Array(25).fill(false);
                    let customKeyActiveCount = 0;
                    let customKeyTimestamp = 0;

                    window.__cpCustomKey = function(slot, pressed) {
                        const s = Number(slot);
                        if (isNaN(s) || s < 0 || s > 24) return;
                        const next = !!pressed;
                        if (customKeySlots[s] === next) return;
                        customKeySlots[s] = next;
                        let count = 0;
                        for (let i = 0; i < 25; i++) {
                            if (customKeySlots[i]) count++;
                        }
                        customKeyActiveCount = count;
                        const ts = nowTs();
                        customKeyTimestamp = ts;
                        virtualGamepadState.timestamp = ts;
                        if (next && !window.__hasPhysicalGamepadConnected) {
                            ensureGamepadConnectedEvent();
                        }
                    };

                    const activeSynthKeys = [];
                    const activeSynthMouseBtns = [];

                    function resolveInputTarget() {
                        return document.querySelector('video') || document.activeElement || document.body || document;
                    }

                    window.__cpSynthKey = function(key, code, keyCode, pressed) {
                        const isDown = !!pressed;
                        const k = String(key || '');
                        const c = String(code || k);
                        const kc = Number(keyCode) || 0;
                        const idx = activeSynthKeys.findIndex(function(item) { return item.code === c; });
                        if (isDown) {
                            if (idx !== -1) return;
                            activeSynthKeys.push({ key: k, code: c, keyCode: kc });
                        } else {
                            if (idx === -1) return;
                            activeSynthKeys.splice(idx, 1);
                        }
                        try {
                            const target = resolveInputTarget();
                            const evt = new KeyboardEvent(isDown ? 'keydown' : 'keyup', {
                                key: k,
                                code: c,
                                keyCode: kc,
                                which: kc,
                                bubbles: true,
                                cancelable: true,
                                composed: true
                            });
                            target.dispatchEvent(evt);
                            window.__lastRealUserInputAt = Date.now();
                        } catch (_e) {}
                    };

                    window.__cpSynthMouse = function(mouseCode, pressed) {
                        const mc = Number(mouseCode);
                        const isDown = !!pressed;
                        const target = resolveInputTarget();
                        if (mc === -104 || mc === -105) {
                            if (!isDown) return;
                            try {
                                const deltaY = (mc === -104) ? -120 : 120;
                                target.dispatchEvent(new WheelEvent('wheel', {
                                    deltaY: deltaY,
                                    bubbles: true,
                                    cancelable: true,
                                    composed: true
                                }));
                                window.__lastRealUserInputAt = Date.now();
                            } catch (_e) {}
                            return;
                        }
                        const btnMap = { '-101': 0, '-102': 2, '-103': 1, '-106': 3, '-107': 4 };
                        const btn = btnMap[String(mc)];
                        if (btn === undefined) return;
                        const idx = activeSynthMouseBtns.indexOf(mc);
                        if (isDown) {
                            if (idx !== -1) return;
                            activeSynthMouseBtns.push(mc);
                        } else {
                            if (idx === -1) return;
                            activeSynthMouseBtns.splice(idx, 1);
                        }
                        try {
                            target.dispatchEvent(new MouseEvent(isDown ? 'mousedown' : 'mouseup', {
                                button: btn,
                                buttons: isDown ? (1 << btn) : 0,
                                bubbles: true,
                                cancelable: true,
                                composed: true
                            }));
                            window.__lastRealUserInputAt = Date.now();
                        } catch (_e) {}
                    };

                    window.__cpCustomKeyReleaseAll = function() {
                        // Nhả các phím/nút chuột tổng hợp theo thứ tự ngược lại
                        for (let i = activeSynthKeys.length - 1; i >= 0; i--) {
                            const item = activeSynthKeys[i];
                            try {
                                resolveInputTarget().dispatchEvent(new KeyboardEvent('keyup', {
                                    key: item.key,
                                    code: item.code,
                                    keyCode: item.keyCode,
                                    which: item.keyCode,
                                    bubbles: true,
                                    cancelable: true,
                                    composed: true
                                }));
                            } catch (_e) {}
                        }
                        activeSynthKeys.length = 0;
                        for (let i = activeSynthMouseBtns.length - 1; i >= 0; i--) {
                            const mc = activeSynthMouseBtns[i];
                            const btnMap = { '-101': 0, '-102': 2, '-103': 1, '-106': 3, '-107': 4 };
                            const btn = btnMap[String(mc)];
                            if (btn !== undefined) {
                                try {
                                    resolveInputTarget().dispatchEvent(new MouseEvent('mouseup', {
                                        button: btn,
                                        buttons: 0,
                                        bubbles: true,
                                        cancelable: true,
                                        composed: true
                                    }));
                                } catch (_e) {}
                            }
                        }
                        activeSynthMouseBtns.length = 0;

                        if (customKeyActiveCount === 0) return;
                        for (let i = 0; i < 25; i++) customKeySlots[i] = false;
                        customKeyActiveCount = 0;
                        const ts = nowTs();
                        customKeyTimestamp = ts;
                        virtualGamepadState.timestamp = ts;
                    };

                    const pooledCustomAxes = [0, 0, 0, 0];
                    function mixCustomKeysIntoSnapshot(btnsArr, axesArr) {
                        if (customKeyActiveCount <= 0) return axesArr;
                        for (let b = 0; b < 17; b++) {
                            if (customKeySlots[b] && btnsArr[b]) {
                                btnsArr[b].pressed = true;
                                btnsArr[b].touched = true;
                                btnsArr[b].value = 1;
                            }
                        }
                        pooledCustomAxes[0] = axesArr[0] || 0;
                        pooledCustomAxes[1] = axesArr[1] || 0;
                        pooledCustomAxes[2] = axesArr[2] || 0;
                        pooledCustomAxes[3] = axesArr[3] || 0;
                        const lx = (customKeySlots[20] ? 1 : 0) - (customKeySlots[19] ? 1 : 0);
                        const ly = (customKeySlots[18] ? 1 : 0) - (customKeySlots[17] ? 1 : 0);
                        const rx = (customKeySlots[24] ? 1 : 0) - (customKeySlots[23] ? 1 : 0);
                        const ry = (customKeySlots[22] ? 1 : 0) - (customKeySlots[21] ? 1 : 0);
                        if (lx !== 0) pooledCustomAxes[0] = Math.max(-1, Math.min(1, pooledCustomAxes[0] + lx));
                        if (ly !== 0) pooledCustomAxes[1] = Math.max(-1, Math.min(1, pooledCustomAxes[1] + ly));
                        if (rx !== 0) pooledCustomAxes[2] = Math.max(-1, Math.min(1, pooledCustomAxes[2] + rx));
                        if (ry !== 0) pooledCustomAxes[3] = Math.max(-1, Math.min(1, pooledCustomAxes[3] + ry));
                        return pooledCustomAxes;
                    }

                    window.__cpReleaseAll = function() {
                        virtViewDownAt = 0;
                        virtShortcutLatched = {};
                        window.__cpCustomKeyReleaseAll();
                        for (let i = 0; i < 4; i++) virtualGamepadState.axes[i] = 0;
                        for (let b = 0; b < 17; b++) {
                            virtualGamepadState.buttons[b].pressed = false;
                            virtualGamepadState.buttons[b].touched = false;
                            virtualGamepadState.buttons[b].value = 0;
                        }
                        virtualGamepadState.timestamp = nowTs();
                    };

                    window.addEventListener('virtual_gamepad_button', function(e) {
                        if (e && e.detail) {
                            window.__cpBtn(e.detail.index, e.detail.pressed, e.detail.value);
                        }
                    });

                    window.addEventListener('virtual_gamepad_axis', function(e) {
                        if (e && e.detail) {
                            const axis = e.detail.axis;
                            const val = e.detail.value;
                            if (axis >= 0 && axis < 4) {
                                ensureGamepadConnectedEvent();
                                virtualGamepadState.axes[axis] = val;
                                virtualGamepadState.timestamp = nowTs();
                            }
                        }
                    });

                    window.addEventListener('virtual_gamepad_axes_pair', function(e) {
                        if (e && e.detail) {
                            window.__cpStick(e.detail.xAxis, e.detail.xVal, e.detail.yAxis, e.detail.yVal);
                        }
                    });

                    window.__lastRealUserInputAt = Date.now();
                    window.__deviceThermalThrottled = false;
                    window.__appInBackground = false;

                    window.__setDeviceThermalThrottled = function(throttled) {
                        const next = !!throttled;
                        if (window.__deviceThermalThrottled === next) return;
                        window.__deviceThermalThrottled = next;
                        // Gỡ ngay lập tức mọi bộ lọc CSS trên <video> khi máy nóng để khôi phục Hardware Overlay trực tiếp
                        if (typeof window.__setClarityPreset === 'function') {
                            window.__setClarityPreset(window.__clarityBoostActive ? (window.__currentClarityPreset || 'BALANCED') : 'OFF');
                        }
                        if (typeof window.__applyVideoAspectAndColorCss === 'function') {
                            window.__applyVideoAspectAndColorCss();
                        }
                    };

                    window.__setAppInBackground = function(inBg) {
                        window.__appInBackground = !!inBg;
                    };

                    window.__touchGamepadTimestampNow = function() {
                        const nowMs = Date.now();
                        virtualGamepadState.timestamp = nowTs();
                        window.__lastUserControlPulseAt = nowMs;
                        window.__lastRealUserInputAt = nowMs;
                    };

                    window.addEventListener('pointerdown', function() {
                        window.__lastRealUserInputAt = Date.now();
                    }, { passive: true });

                    // Anti-AFK Keep-Alive trigger
                    if ($antiAfk) {
                        setInterval(function() {
                            if (location.href.indexOf('/play/launch/') !== -1 && (window.__virtualGamepadEnabled || virtualGamepadActive)) {
                                virtualGamepadState.timestamp = nowTs();
                            }
                        }, 180000);
                    }

                    try {
                        let physViewDownAt = 0;
                        let physShortcutLatched = {};

                        function applyPhysStickDeadzone(x, y, innerDz, outerDz) {
                            const inn = (typeof innerDz === 'number') ? innerDz : 0.0;
                            const out = (typeof outerDz === 'number') ? outerDz : 1.0;
                            if (inn <= 0.001 && out >= 0.999) {
                                return [x, y];
                            }
                            const mag = Math.hypot(x, y);
                            if (mag <= inn || mag < 0.0001) {
                                return [0, 0];
                            }
                            const effOuter = Math.max(inn + 0.05, out);
                            const norm = Math.min(1, Math.max(0, (mag - inn) / (effOuter - inn)));
                            const scale = norm / mag;
                            return [
                                Math.max(-1, Math.min(1, x * scale)),
                                Math.max(-1, Math.min(1, y * scale))
                            ];
                        }

                        const origGetGamepads = navigator.getGamepads ? navigator.getGamepads.bind(navigator) : null;

                        // Zero-allocation pooled buffers cho navigator.getGamepads() (gọi 60-120 lần/giây)
                        // Loại bỏ ~2.500-3.000 cấp phát đối tượng rác/giây gây khựng V8 GC & làm chậm khung hình WebRTC.
                        const pooledPads = [null, null, null, null];
                        const pooledVirtBtns = new Array(17);
                        const pooledRemappedPhysBtns = new Array(17);
                        const pooledMergedBtns = new Array(17);
                        for (let bi = 0; bi < 17; bi++) {
                            pooledVirtBtns[bi] = { pressed: false, touched: false, value: 0 };
                            pooledRemappedPhysBtns[bi] = { pressed: false, touched: false, value: 0 };
                            pooledMergedBtns[bi] = { pressed: false, touched: false, value: 0 };
                        }
                        const pooledVirtAxes = [0, 0, 0, 0];
                        const pooledOutHalfAxes = [0, 0, 0, 0, 0, 0, 0, 0];
                        const pooledPhysProcessedAxes = [0, 0, 0, 0];
                        const pooledMergedAxes = [0, 0, 0, 0];
                        const pooledVirtSnap = {
                            id: virtualGamepadState.id,
                            index: 0,
                            connected: false,
                            timestamp: 0,
                            mapping: "standard",
                            axes: pooledVirtAxes,
                            buttons: pooledVirtBtns,
                            vibrationActuator: virtualVibrationActuator
                        };
                        const pooledMergedPadObj = {
                            id: "",
                            index: 0,
                            connected: true,
                            timestamp: 0,
                            mapping: "standard",
                            axes: pooledPhysProcessedAxes,
                            buttons: pooledRemappedPhysBtns,
                            vibrationActuator: virtualVibrationActuator,
                            hapticActuators: null
                        };
                        const pooledMergedPadSlot0 = {
                            id: "",
                            index: 0,
                            connected: true,
                            timestamp: 0,
                            mapping: "standard",
                            axes: pooledPhysProcessedAxes,
                            buttons: pooledRemappedPhysBtns,
                            vibrationActuator: virtualVibrationActuator,
                            hapticActuators: null
                        };

                        function cloneVirtualGamepadSnapshot() {
                            const srcBtns = virtualGamepadState.buttons;
                            for (let i = 0; i < 17; i++) {
                                const b = srcBtns[i];
                                const dst = pooledVirtBtns[i];
                                dst.pressed = !!b.pressed;
                                dst.touched = !!b.touched;
                                dst.value = b.value || 0;
                            }
                            const srcAxes = virtualGamepadState.axes;
                            pooledVirtAxes[0] = srcAxes[0] || 0;
                            pooledVirtAxes[1] = srcAxes[1] || 0;
                            pooledVirtAxes[2] = srcAxes[2] || 0;
                            pooledVirtAxes[3] = srcAxes[3] || 0;
                            const withCustomAxes = mixCustomKeysIntoSnapshot(pooledVirtBtns, pooledVirtAxes);
                            pooledVirtSnap.id = virtualGamepadState.id;
                            pooledVirtSnap.connected = virtualGamepadState.connected;
                            pooledVirtSnap.timestamp = Math.max(virtualGamepadState.timestamp, customKeyTimestamp);
                            pooledVirtSnap.axes = mixGyroIntoAxesAndButtons(withCustomAxes, pooledVirtBtns);
                            return pooledVirtSnap;
                        }

                        navigator.getGamepads = function() {
                            const real = origGetGamepads ? origGetGamepads() : null;
                            pooledPads[0] = null;
                            pooledPads[1] = null;
                            pooledPads[2] = null;
                            pooledPads[3] = null;
                            let physPad = null;
                            if (real) {
                                const len = Math.min(real.length || 0, 4);
                                for (let i = 0; i < len; i++) {
                                    const pad = real[i];
                                    pooledPads[i] = pad || null;
                                    if (!physPad && pad && pad.connected) {
                                        physPad = pad;
                                    }
                                }
                            }
                            window.__hasPhysicalGamepadConnected = !!physPad;
                            const shouldExposeVirtual = ((!!window.__virtualGamepadEnabled || virtualGamepadActive || gyroInputState.active || customKeyActiveCount > 0) && virtualGamepadState.connected);
                            if (!physPad) {
                                physViewDownAt = 0;
                                if (shouldExposeVirtual) {
                                    pooledPads[0] = cloneVirtualGamepadSnapshot();
                                }
                                return pooledPads;
                            }

                            const pCfg = window.__physControllerConfig || {};
                            const bMap = pCfg.buttonMap || null;
                            const remappedPhysButtons = pooledRemappedPhysBtns;
                            for (let s = 0; s < 17; s++) {
                                const slot = remappedPhysButtons[s];
                                slot.pressed = false;
                                slot.touched = false;
                                slot.value = 0;
                            }
                            const outHalfAxes = pooledOutHalfAxes;
                            for (let h0 = 0; h0 < 8; h0++) outHalfAxes[h0] = 0;

                            const pAxes = physPad.axes;
                            const rawAx0 = (pAxes && typeof pAxes[0] === 'number') ? pAxes[0] : 0;
                            const rawAx1 = (pAxes && typeof pAxes[1] === 'number') ? pAxes[1] : 0;
                            const rawAx2 = (pAxes && typeof pAxes[2] === 'number') ? pAxes[2] : 0;
                            const rawAx3 = (pAxes && typeof pAxes[3] === 'number') ? pAxes[3] : 0;
                            const leftPair = applyPhysStickDeadzone(rawAx0, rawAx1, pCfg.leftInner, pCfg.leftOuter);
                            const rightPair = applyPhysStickDeadzone(rawAx2, rawAx3, pCfg.rightInner, pCfg.rightOuter);

                            const rawBtns = physPad.buttons || [];
                            for (let s = 0; s < 17; s++) {
                                const sb = rawBtns[s];
                                if (!sb) continue;
                                let dst = s;
                                if (bMap) {
                                    const mapped = bMap[s];
                                    if (typeof mapped === 'number' && mapped >= 0 && mapped <= 24) {
                                        dst = mapped;
                                    }
                                }
                                if (dst < 17) {
                                    const targetSlot = remappedPhysButtons[dst];
                                    if (sb.pressed) targetSlot.pressed = true;
                                    if (sb.touched) targetSlot.touched = true;
                                    const val = sb.value || 0;
                                    if (val > targetSlot.value) targetSlot.value = val;
                                } else {
                                    const axisVal = Math.max(sb.value || 0, sb.pressed ? 1 : 0);
                                    const hIdx = dst - 17;
                                    if (axisVal > outHalfAxes[hIdx]) outHalfAxes[hIdx] = axisVal;
                                }
                            }

                            const rawHalfAxes = [
                                leftPair[1] < 0 ? -leftPair[1] : 0,   // 17: L Up
                                leftPair[1] > 0 ?  leftPair[1] : 0,   // 18: L Down
                                leftPair[0] < 0 ? -leftPair[0] : 0,   // 19: L Left
                                leftPair[0] > 0 ?  leftPair[0] : 0,   // 20: L Right
                                rightPair[1] < 0 ? -rightPair[1] : 0, // 21: R Up
                                rightPair[1] > 0 ?  rightPair[1] : 0, // 22: R Down
                                rightPair[0] < 0 ? -rightPair[0] : 0, // 23: R Left
                                rightPair[0] > 0 ?  rightPair[0] : 0  // 24: R Right
                            ];
                            for (let h = 0; h < 8; h++) {
                                const mag = rawHalfAxes[h];
                                if (mag <= 0) continue;
                                const srcCode = 17 + h;
                                let dst = srcCode;
                                if (bMap) {
                                    const mapped = bMap[srcCode];
                                    if (typeof mapped === 'number' && mapped >= 0 && mapped <= 24) {
                                        dst = mapped;
                                    }
                                }
                                if (dst < 17) {
                                    const targetSlot = remappedPhysButtons[dst];
                                    if (mag > targetSlot.value) targetSlot.value = mag;
                                    if (mag >= 0.45) targetSlot.pressed = true;
                                    if (mag >= 0.15) targetSlot.touched = true;
                                } else {
                                    const dIdx = dst - 17;
                                    if (mag > outHalfAxes[dIdx]) outHalfAxes[dIdx] = mag;
                                }
                            }

                            // Non-blocking View (button 8) combo shortcut detection:
                            const viewPressed = !!remappedPhysButtons[8].pressed;
                            if (viewPressed) {
                                if (physViewDownAt === 0) {
                                    physViewDownAt = Date.now();
                                } else if (pCfg.shortcutsEnabled && (Date.now() - physViewDownAt >= 400)) {
                                    for (let b = 0; b < 17; b++) {
                                        if (b === 8) continue;
                                        const act = checkComboShortcutMatch(b);
                                        if (act) {
                                            const btnSlot = remappedPhysButtons[b];
                                            if (btnSlot.pressed) {
                                                if (!physShortcutLatched[b]) {
                                                    physShortcutLatched[b] = true;
                                                    if (window.CloudPlayBridge && typeof window.CloudPlayBridge.onControllerShortcut === 'function') {
                                                        window.CloudPlayBridge.onControllerShortcut(act);
                                                    }
                                                }
                                                btnSlot.pressed = false;
                                                btnSlot.touched = false;
                                                btnSlot.value = 0;
                                            } else {
                                                physShortcutLatched[b] = false;
                                            }
                                        }
                                    }
                                }
                            } else if (physViewDownAt !== 0) {
                                physViewDownAt = 0;
                                for (const k in physShortcutLatched) {
                                    physShortcutLatched[k] = false;
                                }
                            }

                            pooledPhysProcessedAxes[0] = Math.max(-1, Math.min(1, outHalfAxes[3] - outHalfAxes[2]));
                            pooledPhysProcessedAxes[1] = Math.max(-1, Math.min(1, outHalfAxes[1] - outHalfAxes[0]));
                            pooledPhysProcessedAxes[2] = Math.max(-1, Math.min(1, outHalfAxes[7] - outHalfAxes[6]));
                            pooledPhysProcessedAxes[3] = Math.max(-1, Math.min(1, outHalfAxes[5] - outHalfAxes[4]));

                            const padIdx = physPad.index || 0;
                            let outAxes = pooledPhysProcessedAxes;
                            let outButtons = remappedPhysButtons;
                            let outTimestamp = physPad.timestamp || nowTs();

                            if (shouldExposeVirtual) {
                                const vBtns = virtualGamepadState.buttons;
                                for (let b = 0; b < 17; b++) {
                                    const vb = vBtns[b];
                                    const pb = remappedPhysButtons[b];
                                    const vv = vb.value || 0;
                                    const pv = pb.value || 0;
                                    const mb = pooledMergedBtns[b];
                                    mb.pressed = !!(vb.pressed || pb.pressed);
                                    mb.touched = !!(vb.touched || pb.touched);
                                    mb.value = vv >= pv ? vv : pv;
                                }
                                const vAxes = virtualGamepadState.axes;
                                for (let a = 0; a < 4; a++) {
                                    const va = vAxes[a] || 0;
                                    const pa = pooledPhysProcessedAxes[a] || 0;
                                    pooledMergedAxes[a] = Math.abs(va) >= Math.abs(pa) ? va : pa;
                                }
                                outTimestamp = Math.max(physPad.timestamp || 0, virtualGamepadState.timestamp);
                                outAxes = pooledMergedAxes;
                                outButtons = pooledMergedBtns;
                            }
                            if (customKeyActiveCount > 0) {
                                outAxes = mixCustomKeysIntoSnapshot(outButtons, outAxes);
                                if (customKeyTimestamp > outTimestamp) {
                                    outTimestamp = customKeyTimestamp;
                                }
                            }
                            outAxes = mixGyroIntoAxesAndButtons(outAxes, outButtons);
                            if (gyroInputState.timestamp > outTimestamp) {
                                outTimestamp = gyroInputState.timestamp;
                            }

                            const physVib = physPad.vibrationActuator;
                            const combinedVibActuator = (shouldExposeVirtual && physVib && typeof physVib.playEffect === 'function') ? {
                                type: physVib.type || "dual-rumble",
                                playEffect: function(type, params) {
                                    try { virtualVibrationActuator.playEffect(type, params); } catch (e) {}
                                    try { return physVib.playEffect(type, params); } catch (e) { return Promise.resolve("complete"); }
                                },
                                reset: function() {
                                    try { virtualVibrationActuator.reset(); } catch (e) {}
                                    try { if (typeof physVib.reset === 'function') return physVib.reset(); } catch (e) {}
                                    return Promise.resolve("complete");
                                }
                            } : (physVib || virtualVibrationActuator);

                            pooledMergedPadObj.id = physPad.id || virtualGamepadState.id;
                            pooledMergedPadObj.index = padIdx;
                            pooledMergedPadObj.connected = true;
                            pooledMergedPadObj.timestamp = outTimestamp;
                            pooledMergedPadObj.mapping = physPad.mapping || "standard";
                            pooledMergedPadObj.axes = outAxes;
                            pooledMergedPadObj.buttons = outButtons;
                            pooledMergedPadObj.vibrationActuator = combinedVibActuator;
                            pooledMergedPadObj.hapticActuators = physPad.hapticActuators;

                            pooledPads[padIdx] = pooledMergedPadObj;
                            if (padIdx !== 0 && !pooledPads[0]) {
                                pooledMergedPadSlot0.id = pooledMergedPadObj.id;
                                pooledMergedPadSlot0.index = 0;
                                pooledMergedPadSlot0.connected = true;
                                pooledMergedPadSlot0.timestamp = outTimestamp;
                                pooledMergedPadSlot0.mapping = pooledMergedPadObj.mapping;
                                pooledMergedPadSlot0.axes = outAxes;
                                pooledMergedPadSlot0.buttons = outButtons;
                                pooledMergedPadSlot0.vibrationActuator = combinedVibActuator;
                                pooledMergedPadSlot0.hapticActuators = physPad.hapticActuators;
                                pooledPads[0] = pooledMergedPadSlot0;
                            }
                            return pooledPads;
                        };
                    } catch(e) {}

                    // ==========================================
                    // 7. Dynamic Clarity Boost Ultra Controller (Zero-DOM adoptedStyleSheets to prevent React #418 Hydration mismatch)
                    // ==========================================
                    window.__cpAdoptedSheets = window.__cpAdoptedSheets || Object.create(null);
                    window.__cpPendingCss = window.__cpPendingCss || Object.create(null);

                    window.__cpSetDynamicCss = function(key, cssText) {
                        try {
                            const nextCss = (cssText || '').trim();
                            if (!nextCss && !window.__cpAdoptedSheets[key] && !window.__cpPendingCss[key]) {
                                return;
                            }
                            window.__cpPendingCss[key] = nextCss;
                            if (typeof CSSStyleSheet !== 'undefined' && document && Array.isArray(document.adoptedStyleSheets)) {
                                let entry = window.__cpAdoptedSheets[key];
                                if (!entry) {
                                    if (!nextCss) return;
                                    const sheet = new CSSStyleSheet();
                                    entry = { sheet: sheet, lastCss: null };
                                    window.__cpAdoptedSheets[key] = entry;
                                    if (document.adoptedStyleSheets.indexOf(sheet) === -1) {
                                        document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sheet]);
                                    }
                                }
                                if (entry.lastCss !== nextCss && typeof entry.sheet.replaceSync === 'function') {
                                    entry.sheet.replaceSync(nextCss);
                                    entry.lastCss = nextCss;
                                }
                                return;
                            }
                        } catch (e) {}
                    };

                    document.addEventListener('DOMContentLoaded', function() {
                        try {
                            const pending = window.__cpPendingCss || {};
                            for (const k in pending) {
                                if (pending[k]) window.__cpSetDynamicCss(k, pending[k]);
                            }
                        } catch (e) {}
                    }, { once: true });

                    let lastAppliedClarityCss = '';
                    function getPresetCss(preset) {
                        switch(preset) {
                            case 'ULTRA_SHARP':
                                return 'filter: contrast(1.12) saturate(1.14) brightness(1.02) !important; image-rendering: -webkit-optimize-contrast !important; backface-visibility: hidden;';
                            case 'OLED_PUNCH':
                                return 'filter: contrast(1.16) saturate(1.20) !important; backface-visibility: hidden;';
                            case 'OFF':
                                return '';
                            case 'BALANCED':
                            default:
                                return 'filter: contrast(1.06) saturate(1.08) !important; image-rendering: -webkit-optimize-contrast !important; backface-visibility: hidden;';
                        }
                    }

                    window.__currentClarityPreset = "$clarityPreset";
                    window.__setClarityPreset = function(preset) {
                        try {
                            if (preset && preset !== 'OFF') {
                                window.__currentClarityPreset = preset;
                            } else if (preset === 'OFF') {
                                window.__clarityBoostActive = false;
                            }
                            const gt = window.__graphicsTuning || {};
                            const isLowEndOrThermal = !!(gt.lowEndDeviceMode || window.__deviceThermalThrottled || (window.__networkProfile && window.__networkProfile.lowEndDeviceMode));
                            // Khi bật Chế độ máy yếu hoặc máy đang quá nhiệt, tự động giữ <video> nguyên bản (không gắn CSS filter)
                            // để Android SurfaceFlinger dùng Hardware Overlay zero-copy trực tiếp khi không quay video.
                            const css = isLowEndOrThermal ? '' : getPresetCss(preset);
                            const nextBlock = css ? (`
                                video#stream-video, video[data-testid="stream-video"], #segmented-video video, canvas#__cp_record_mirror_canvas {
                                    ` + css + `
                                }
                            `) : '';
                            if (nextBlock !== lastAppliedClarityCss) {
                                lastAppliedClarityCss = nextBlock;
                                window.__cpSetDynamicCss('clarity-boost', nextBlock);
                            }
                        } catch (e) {}
                    };

                    window.__toggleClarityBoost = function(active) {
                        window.__clarityBoostActive = !!active;
                        if (active) {
                            window.__highDecodeStreakForClarity = 0;
                            const targetPreset = (window.__currentClarityPreset && window.__currentClarityPreset !== 'OFF')
                                ? window.__currentClarityPreset
                                : "$clarityPreset";
                            window.__setClarityPreset(targetPreset === 'OFF' ? 'BALANCED' : targetPreset);
                        } else {
                            window.__setClarityPreset("OFF");
                        }
                    };

                    // ==========================================
                    // 7B. Graphics Render Scale, Color Filter & Direct Stream Recorder
                    // ==========================================
                    let lastAppliedVideoAspectCss = '';
                    let lastAppliedGpuCss = '';

                    window.__applyVideoAspectAndColorCss = function() {
                        try {
                            const gt = window.__graphicsTuning || {};
                            const isLowEnd = !!(gt.lowEndDeviceMode || window.__deviceThermalThrottled || (window.__networkProfile && window.__networkProfile.lowEndDeviceMode));
                            const vc = window.__videoDisplayConfig || {};
                            const contrast = (typeof vc.contrast === 'number') ? (vc.contrast / 100.0) : 1.00;
                            const saturation = (typeof vc.saturation === 'number') ? (vc.saturation / 100.0) : 1.00;
                            const brightness = (typeof vc.brightness === 'number') ? (vc.brightness / 100.0) : 1.00;

                            const isDefaultColor = Math.abs(contrast - 1.00) < 0.015 &&
                                Math.abs(saturation - 1.00) < 0.015 &&
                                Math.abs(brightness - 1.00) < 0.015;

                            // Preserve Android zero-copy SurfaceControl Hardware Overlay by keeping <video> free of CSS filters by default or in Low-End mode
                            if (isDefaultColor || isLowEnd) {
                                if (lastAppliedVideoAspectCss !== '') {
                                    lastAppliedVideoAspectCss = '';
                                    window.__cpSetDynamicCss('video-color', '');
                                }
                                return;
                            }

                            const nextCss = `
                                video#stream-video, video[data-testid="stream-video"], #segmented-video video, canvas#__cp_record_mirror_canvas {
                                    filter: contrast(` + contrast.toFixed(2) + `) saturate(` + saturation.toFixed(2) + `) brightness(` + brightness.toFixed(2) + `) !important;
                                }
                            `;
                            if (nextCss !== lastAppliedVideoAspectCss) {
                                lastAppliedVideoAspectCss = nextCss;
                                window.__cpSetDynamicCss('video-color', nextCss);
                            }
                        } catch (e) {}
                    };

                    window.__updateVideoDisplayConfig = function(conf) {
                        if (!conf) return;
                        window.__videoDisplayConfig = Object.assign(window.__videoDisplayConfig || {}, conf);
                        window.__applyVideoAspectAndColorCss();
                    };

                    window.__applyGpuAndRenderScaleCss = function() {
                        try {
                            const gt = window.__graphicsTuning || {};
                            const isLowEnd = !!(gt.lowEndDeviceMode || (window.__networkProfile && window.__networkProfile.lowEndDeviceMode));
                            const reduceGpu = !!(gt.gpuLoadReduction || isLowEnd);

                            let cssRules = '';
                            if (reduceGpu) {
                                // Chỉ tắt hiệu ứng làm mờ nặng (backdrop-filter / box-shadow) để nhẹ GPU;
                                // Dùng adoptedStyleSheets để không chèn thẻ <style> vào <head> gây lỗi React #418 trên play.xbox.com
                                cssRules += `
                                    [class*="background" i], [class*="ambient" i], [class*="blur" i], [class*="shimmer" i] {
                                        backdrop-filter: none !important;
                                        -webkit-backdrop-filter: none !important;
                                        box-shadow: none !important;
                                    }
                                `;
                            }
                            if (cssRules !== lastAppliedGpuCss) {
                                lastAppliedGpuCss = cssRules;
                                window.__cpSetDynamicCss('gpu-load', cssRules);
                            }
                        } catch (e) {}
                    };

                    window.__updateGraphicsTuning = function(conf) {
                        if (!conf) return;
                        window.__graphicsTuning = Object.assign(window.__graphicsTuning || {}, conf);
                        window.__applyGpuAndRenderScaleCss();
                        window.__applyVideoAspectAndColorCss();
                        if (typeof window.__setClarityPreset === 'function') {
                            window.__setClarityPreset(window.__clarityBoostActive ? (window.__currentClarityPreset || 'BALANCED') : 'OFF');
                        }
                    };

                    let recordMirrorCanvas = null;
                    let recordMirrorCtx = null;
                    let recordMirrorRafId = null;
                    let lastMirrorRectKey = '';

                    function stopRecordingCanvasMirror() {
                        if (recordMirrorRafId !== null) {
                            cancelAnimationFrame(recordMirrorRafId);
                            recordMirrorRafId = null;
                        }
                        if (recordMirrorCanvas) {
                            try { recordMirrorCanvas.remove(); } catch (e) {}
                            recordMirrorCanvas = null;
                        }
                        recordMirrorCtx = null;
                        lastMirrorRectKey = '';
                    }

                    function startRecordingCanvasMirror() {
                        stopRecordingCanvasMirror();

                        function findActiveStreamVideo() {
                            const candidates = document.querySelectorAll('video#stream-video, video[data-testid="stream-video"], #segmented-video video, #game-stream video, video');
                            let best = null;
                            let bestArea = 0;
                            for (let i = 0; i < candidates.length; i++) {
                                const v = candidates[i];
                                if (!v) continue;
                                const r = v.getBoundingClientRect ? v.getBoundingClientRect() : null;
                                const area = r ? (r.width * r.height) : 0;
                                if ((v.videoWidth > 0 && v.videoHeight > 0) || area > bestArea) {
                                    best = v;
                                    bestArea = area;
                                    if (v.videoWidth > 0 && v.videoHeight > 0 && area > 10000) break;
                                }
                            }
                            return best;
                        }

                        function renderMirrorTick() {
                            if (!window.__isRecordingPerformanceMode) {
                                stopRecordingCanvasMirror();
                                return;
                            }
                            try {
                                const video = findActiveStreamVideo();
                                if (video && video.readyState >= 2 && video.videoWidth > 0 && video.videoHeight > 0) {
                                    if (!recordMirrorCanvas || !recordMirrorCanvas.isConnected) {
                                        const c = document.createElement('canvas');
                                        c.id = '__cp_record_mirror_canvas';
                                        c.style.cssText = 'position:fixed !important;left:0px;top:0px;width:100vw;height:100vh;pointer-events:none !important;user-select:none !important;opacity:0.998 !important;background:transparent !important;transform:translateZ(0) !important;';
                                        const parent = video.parentElement || document.body || document.documentElement;
                                        if (parent) {
                                            if (video.nextSibling) {
                                                parent.insertBefore(c, video.nextSibling);
                                            } else {
                                                parent.appendChild(c);
                                            }
                                        }
                                        recordMirrorCanvas = c;
                                        recordMirrorCtx = c.getContext('2d', { alpha: false, desynchronized: false }) || c.getContext('2d');
                                        lastMirrorRectKey = '';
                                    }

                                    const vw = video.videoWidth;
                                    const vh = video.videoHeight;
                                    const maxH = 720;
                                    const scale = vh > maxH ? (maxH / vh) : 1.0;
                                    const targetW = Math.max(320, Math.round((vw * scale) / 2) * 2);
                                    const targetH = Math.max(180, Math.round((vh * scale) / 2) * 2);
                                    if (recordMirrorCanvas.width !== targetW || recordMirrorCanvas.height !== targetH) {
                                        recordMirrorCanvas.width = targetW;
                                        recordMirrorCanvas.height = targetH;
                                    }

                                    const rect = video.getBoundingClientRect ? video.getBoundingClientRect() : null;
                                    if (rect && rect.width > 32 && rect.height > 32) {
                                        const cs = window.getComputedStyle ? window.getComputedStyle(video) : null;
                                        const objFit = (cs && cs.objectFit) ? cs.objectFit : 'contain';
                                        const zIdx = (cs && cs.zIndex && cs.zIndex !== 'auto') ? cs.zIndex : 'auto';
                                        let drawL = rect.left;
                                        let drawT = rect.top;
                                        let drawW = rect.width;
                                        let drawH = rect.height;
                                        if (objFit === 'contain' && vw > 0 && vh > 0) {
                                            const videoAspect = vw / vh;
                                            const boxAspect = rect.width / rect.height;
                                            if (boxAspect > videoAspect) {
                                                drawH = rect.height;
                                                drawW = rect.height * videoAspect;
                                                drawL = rect.left + (rect.width - drawW) * 0.5;
                                            } else if (boxAspect < videoAspect) {
                                                drawW = rect.width;
                                                drawH = rect.width / videoAspect;
                                                drawT = rect.top + (rect.height - drawH) * 0.5;
                                            }
                                        }
                                        const rl = Math.round(drawL);
                                        const rt = Math.round(drawT);
                                        const rw = Math.round(drawW);
                                        const rh = Math.round(drawH);
                                        const nextKey = rl + ',' + rt + ',' + rw + ',' + rh + ',' + objFit + ',' + zIdx;
                                        if (nextKey !== lastMirrorRectKey) {
                                            lastMirrorRectKey = nextKey;
                                            recordMirrorCanvas.style.left = rl + 'px';
                                            recordMirrorCanvas.style.top = rt + 'px';
                                            recordMirrorCanvas.style.width = rw + 'px';
                                            recordMirrorCanvas.style.height = rh + 'px';
                                            recordMirrorCanvas.style.zIndex = zIdx;
                                        }
                                    }

                                    if (recordMirrorCtx) {
                                        recordMirrorCtx.drawImage(video, 0, 0, recordMirrorCanvas.width, recordMirrorCanvas.height);
                                    }
                                }
                            } catch (e) {}

                            if (window.__isRecordingPerformanceMode) {
                                recordMirrorRafId = requestAnimationFrame(renderMirrorTick);
                            }
                        }

                        recordMirrorRafId = requestAnimationFrame(renderMirrorTick);
                    }

                    window.__setRecordingPerformanceMode = function(active) {
                        window.__isRecordingPerformanceMode = !!active;
                        if (active) {
                            if (window.__pauseTranslator) window.__pauseTranslator();
                            if (document.documentElement) {
                                document.documentElement.style.touchAction = 'none';
                                document.documentElement.style.userSelect = 'none';
                                document.documentElement.style.webkitUserSelect = 'none';
                            }
                            // Ngăn Chromium tách <video> sang SurfaceControl Hardware Underlay (gây lỗ đen VideoHoleDrawQuad khi PixelCopy chụp Window)
                            window.__cpSetDynamicCss('recording-compositor-fix', `
                                video#stream-video, video[data-testid="stream-video"], #segmented-video video, #game-stream video, video {
                                    border-radius: 1.5px !important;
                                    opacity: 0.998 !important;
                                }
                            `);
                            startRecordingCanvasMirror();
                        } else {
                            stopRecordingCanvasMirror();
                            window.__cpSetDynamicCss('recording-compositor-fix', '');
                            const isLowEnd = !!(window.__networkProfile && window.__networkProfile.lowEndDeviceMode);
                            if (!isLowEnd && location.href.indexOf('/launch/') === -1 && window.__resumeTranslator) {
                                window.__resumeTranslator();
                            }
                        }
                    };

                    let activeMediaRecorder = null;
                    let activeClonedTracks = [];
                    let activeAudioTapCtx = null;
                    let activeAudioTapSource = null;
                    let activeAudioTapProcessor = null;
                    let activeAudioTapGain = null;
                    let activeAudioTapClone = null;
                    let activeAudioTapHelperEl = null;
                    let activeAudioTapRetryTimer = null;

                    // Lazily create shared 48kHz AudioContext ONLY when screen recording is actually started
                    // (WebView has mediaPlaybackRequiresUserGesture = false so no touchstart listener is needed)
                    function ensureUnlockedSharedAudioContext() {
                        try {
                            const AudioCtxClass = window.AudioContext || window.webkitAudioContext;
                            if (!AudioCtxClass) return null;
                            if (!window.__sharedRecordAudioCtx || window.__sharedRecordAudioCtx.state === 'closed') {
                                window.__sharedRecordAudioCtx = new AudioCtxClass({ sampleRate: 48000 });
                            }
                            if (window.__sharedRecordAudioCtx.state === 'suspended' && typeof window.__sharedRecordAudioCtx.resume === 'function') {
                                window.__sharedRecordAudioCtx.resume();
                            }
                            return window.__sharedRecordAudioCtx;
                        } catch (e) {
                            return null;
                        }
                    }

                    // Lightweight reference capture on HTMLMediaElement.play only (no AudioNode.connect hook overhead)
                    try {
                        if (typeof HTMLMediaElement !== 'undefined' && HTMLMediaElement.prototype && !HTMLMediaElement.prototype.__audioHooked) {
                            HTMLMediaElement.prototype.__audioHooked = true;
                            const origMediaPlay = HTMLMediaElement.prototype.play;
                            HTMLMediaElement.prototype.play = function(...args) {
                                try {
                                    if (this.srcObject && typeof this.srcObject.getAudioTracks === 'function') {
                                        const at = this.srcObject.getAudioTracks();
                                        if (at && at.length > 0 && at[0].readyState === 'live') {
                                            window.__capturedGameAudioTrack = at[0];
                                            window.__capturedAudioElement = this;
                                        }
                                    } else if (this.tagName && this.tagName.toLowerCase() === 'audio') {
                                        window.__capturedAudioElement = this;
                                    }
                                } catch (e) {}
                                return origMediaPlay.apply(this, args);
                            };
                        }
                    } catch (e) {}

                    window.__findLiveGameAudioTrack = function() {
                        try {
                            // 1. Check direct captured track from ontrack / play / AudioContext
                            if (window.__capturedGameAudioTrack && window.__capturedGameAudioTrack.readyState === 'live') {
                                return window.__capturedGameAudioTrack;
                            }
                            // 2. Check activeWebRtcTracks dictionary
                            if (window.__activeWebRtcTracks && window.__activeWebRtcTracks.audio && window.__activeWebRtcTracks.audio.readyState === 'live') {
                                window.__capturedGameAudioTrack = window.__activeWebRtcTracks.audio;
                                return window.__capturedGameAudioTrack;
                            }
                            // 3. Scan ALL RTCPeerConnection instances (not just the latest one)
                            const pcs = window.__allPeerConnections || (window.__activePeerConnection ? [window.__activePeerConnection] : []);
                            for (let p = pcs.length - 1; p >= 0; p--) {
                                const pc = pcs[p];
                                if (pc && typeof pc.getReceivers === 'function') {
                                    const recs = pc.getReceivers();
                                    for (let r = 0; r < recs.length; r++) {
                                        const t = recs[r] && recs[r].track;
                                        if (t && t.kind === 'audio' && t.readyState === 'live') {
                                            window.__capturedGameAudioTrack = t;
                                            return t;
                                        }
                                    }
                                }
                            }
                            // 4. Check captured detached <audio> element
                            if (window.__capturedAudioElement) {
                                const el = window.__capturedAudioElement;
                                if (el.srcObject && typeof el.srcObject.getAudioTracks === 'function') {
                                    const at = el.srcObject.getAudioTracks();
                                    if (at && at.length > 0 && at[0].readyState === 'live') {
                                        window.__capturedGameAudioTrack = at[0];
                                        return at[0];
                                    }
                                }
                                const capFn = el.captureStream || el.mozCaptureStream;
                                if (typeof capFn === 'function') {
                                    const cs = capFn.call(el);
                                    const at = cs && cs.getAudioTracks ? cs.getAudioTracks() : [];
                                    if (at && at.length > 0 && at[0].readyState === 'live') {
                                        window.__capturedGameAudioTrack = at[0];
                                        return at[0];
                                    }
                                }
                            }
                            // 5. Check all DOM <audio> and <video> elements
                            const mediaEls = document.querySelectorAll('audio, video');
                            for (let m = 0; m < mediaEls.length; m++) {
                                const mEl = mediaEls[m];
                                if (mEl.srcObject && typeof mEl.srcObject.getAudioTracks === 'function') {
                                    const at = mEl.srcObject.getAudioTracks();
                                    if (at && at.length > 0 && at[0].readyState === 'live') {
                                        window.__capturedGameAudioTrack = at[0];
                                        return at[0];
                                    }
                                }
                            }
                        } catch (e) {}
                        return null;
                    };

                    window.__stopLiveAudioPcmTap = function() {
                        if (activeAudioTapRetryTimer) {
                            clearInterval(activeAudioTapRetryTimer);
                            activeAudioTapRetryTimer = null;
                        }
                        try {
                            if (activeAudioTapProcessor) {
                                activeAudioTapProcessor.onaudioprocess = null;
                                activeAudioTapProcessor.disconnect();
                            }
                        } catch (e) {}
                        try {
                            if (activeAudioTapSource && !activeAudioTapSource.__isExistingGameNode) {
                                activeAudioTapSource.disconnect();
                            }
                        } catch (e) {}
                        try {
                            if (activeAudioTapGain) activeAudioTapGain.disconnect();
                        } catch (e) {}
                        try {
                            if (activeAudioTapHelperEl) {
                                activeAudioTapHelperEl.pause();
                                activeAudioTapHelperEl.srcObject = null;
                                activeAudioTapHelperEl.remove();
                            }
                        } catch (e) {}
                        try {
                            if (activeAudioTapClone) activeAudioTapClone.stop();
                        } catch (e) {}
                        activeAudioTapProcessor = null;
                        activeAudioTapSource = null;
                        activeAudioTapGain = null;
                        activeAudioTapClone = null;
                        activeAudioTapHelperEl = null;
                        activeAudioTapCtx = null;
                    };

                    window.__startLiveAudioPcmTap = function() {
                        window.__stopLiveAudioPcmTap();
                        function buildPcmProcessor(ctx) {
                            const processor = ctx.createScriptProcessor(4096, 2, 2);
                            processor.__isCloudPlayTapNode = true;
                            const zeroGain = ctx.createGain();
                            zeroGain.__isCloudPlayTapNode = true;
                            zeroGain.gain.value = 0.0;
                            const reusablePcm16 = new Int16Array(8192);
                            const reusableBytes = new Uint8Array(reusablePcm16.buffer);

                            processor.onaudioprocess = function(audioEvt) {
                                try {
                                    if (!window.CloudPlayBridge || !window.CloudPlayBridge.onScreenRecordAudioPcm) return;
                                    const inBuf = audioEvt.inputBuffer;
                                    const chCount = inBuf.numberOfChannels || 1;
                                    const left = inBuf.getChannelData(0);
                                    const right = chCount > 1 ? inBuf.getChannelData(1) : left;
                                    const frames = Math.min(left.length, 4096);
                                    let hasSignal = false;
                                    for (let i = 0, j = 0; i < frames; i++) {
                                        let sL = left[i];
                                        let sR = right[i];
                                        if (!hasSignal && (sL > 0.0002 || sL < -0.0002 || sR > 0.0002 || sR < -0.0002)) {
                                            hasSignal = true;
                                        }
                                        sL = sL < -1.0 ? -1.0 : (sL > 1.0 ? 1.0 : sL);
                                        sR = sR < -1.0 ? -1.0 : (sR > 1.0 ? 1.0 : sR);
                                        reusablePcm16[j++] = sL < 0 ? (sL * 0x8000) : (sL * 0x7FFF);
                                        reusablePcm16[j++] = sR < 0 ? (sR * 0x8000) : (sR * 0x7FFF);
                                    }
                                    // Skip bridge IPC on pure silence; native AAC encoder automatically fills continuous silent frames
                                    if (!hasSignal) return;
                                    const byteLen = frames * 4;
                                    let binary = '';
                                    const chunkLen = 8192;
                                    for (let offset = 0; offset < byteLen; offset += chunkLen) {
                                        const slice = reusableBytes.subarray(offset, Math.min(offset + chunkLen, byteLen));
                                        binary += String.fromCharCode.apply(null, slice);
                                    }
                                    const b64 = window.btoa(binary);
                                    window.CloudPlayBridge.onScreenRecordAudioPcm(b64, ctx.sampleRate || 48000, 2);
                                } catch (pcmErr) {}
                            };
                            processor.connect(zeroGain);
                            zeroGain.connect(ctx.destination);
                            return { processor: processor, zeroGain: zeroGain };
                        }

                        function tryAttachAudioTap() {
                            if (activeAudioTapProcessor) return true;
                            // Path A: Tap xCloud's own running WebAudio destination node directly if present
                            if (window.__lastConnectedGameAudioNode && window.__lastConnectedGameAudioCtx && window.__lastConnectedGameAudioCtx.state !== 'closed') {
                                try {
                                    const gameCtx = window.__lastConnectedGameAudioCtx;
                                    if (gameCtx.state === 'suspended' && typeof gameCtx.resume === 'function') gameCtx.resume();
                                    const nodes = buildPcmProcessor(gameCtx);
                                    window.__lastConnectedGameAudioNode.__isExistingGameNode = true;
                                    window.__lastConnectedGameAudioNode.connect(nodes.processor);
                                    activeAudioTapCtx = gameCtx;
                                    activeAudioTapSource = window.__lastConnectedGameAudioNode;
                                    activeAudioTapProcessor = nodes.processor;
                                    activeAudioTapGain = nodes.zeroGain;
                                    return true;
                                } catch (e) {}
                            }

                            // Path B: Tap WebRTC live audio MediaStreamTrack + helper <audio> pump (fixes Chromium crbug.com/933677)
                            const liveTrack = window.__findLiveGameAudioTrack();
                            if (!liveTrack) return false;
                            const ctx = ensureUnlockedSharedAudioContext();
                            if (!ctx) return false;
                            try {
                                if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
                                    ctx.resume();
                                }
                                const cloned = (typeof liveTrack.clone === 'function') ? liveTrack.clone() : liveTrack;
                                if (cloned !== liveTrack) activeAudioTapClone = cloned;
                                const mediaStream = new MediaStream([cloned]);

                                // Chromium WebRTC WebAudio workaround (crbug.com/933677):
                                // Attach mediaStream to a playing near-zero-volume <audio> element so Chromium decodes & pumps PCM samples
                                try {
                                    const helperAudio = document.createElement('audio');
                                    helperAudio.srcObject = mediaStream;
                                    helperAudio.muted = false;
                                    helperAudio.volume = 0.001;
                                    helperAudio.autoplay = true;
                                    helperAudio.playsInline = true;
                                    helperAudio.style.cssText = 'position:fixed;width:1px;height:1px;opacity:0;pointer-events:none;left:-9999px;';
                                    if (document.body) document.body.appendChild(helperAudio);
                                    const playPromise = helperAudio.play();
                                    if (playPromise && typeof playPromise.catch === 'function') {
                                        playPromise.catch(function() {});
                                    }
                                    activeAudioTapHelperEl = helperAudio;
                                } catch (helperErr) {}

                                const source = ctx.createMediaStreamSource(mediaStream);
                                const nodes = buildPcmProcessor(ctx);
                                source.connect(nodes.processor);

                                activeAudioTapCtx = ctx;
                                activeAudioTapSource = source;
                                activeAudioTapProcessor = nodes.processor;
                                activeAudioTapGain = nodes.zeroGain;
                                return true;
                            } catch (e) {
                                return false;
                            }
                        }

                        if (!tryAttachAudioTap()) {
                            activeAudioTapRetryTimer = setInterval(function() {
                                if (tryAttachAudioTap() && activeAudioTapRetryTimer) {
                                    clearInterval(activeAudioTapRetryTimer);
                                    activeAudioTapRetryTimer = null;
                                }
                            }, 800);
                        }
                    };

                    function cleanupClonedRecordingTracks() {
                        try {
                            if (activeClonedTracks && activeClonedTracks.length > 0) {
                                for (let i = 0; i < activeClonedTracks.length; i++) {
                                    try { activeClonedTracks[i].stop(); } catch (e) {}
                                }
                            }
                        } catch (e) {}
                        activeClonedTracks = [];
                    }

                    window.__startZeroLagStreamRecorder = function(width, height, fps, bitrateBps, captureEngine) {
                        try {
                            // Always start the WebAudio stereo PCM tap so native AAC audio encoding captures game sound in ALL modes
                            window.__startLiveAudioPcmTap();

                            if (captureEngine === 'HARDWARE_SCREEN') {
                                return "FALLBACK_NATIVE";
                            }
                            if (typeof MediaRecorder === 'undefined') return "FALLBACK_NATIVE";

                            if (activeMediaRecorder && activeMediaRecorder.state !== 'inactive') {
                                try { activeMediaRecorder.stop(); } catch (e) {}
                            }
                            cleanupClonedRecordingTracks();

                            const video = document.querySelector('video#stream-video, video[data-testid="stream-video"], #segmented-video video, video');
                            let rawSourceStream = null;
                            if (video && video.srcObject && typeof video.srcObject.getVideoTracks === 'function' && video.srcObject.getVideoTracks().length > 0) {
                                rawSourceStream = video.srcObject;
                            } else if (window.__activeWebRtcMediaStream && typeof window.__activeWebRtcMediaStream.getVideoTracks === 'function' && window.__activeWebRtcMediaStream.getVideoTracks().length > 0) {
                                rawSourceStream = window.__activeWebRtcMediaStream;
                            } else if (window.__activeWebRtcTracks && window.__activeWebRtcTracks.video) {
                                const tracksArr = [window.__activeWebRtcTracks.video];
                                if (window.__activeWebRtcTracks.audio) tracksArr.push(window.__activeWebRtcTracks.audio);
                                rawSourceStream = new MediaStream(tracksArr);
                            } else if (video && typeof video.captureStream === 'function') {
                                rawSourceStream = video.captureStream(fps || 30);
                            } else if (video && typeof video.mozCaptureStream === 'function') {
                                rawSourceStream = video.mozCaptureStream(fps || 30);
                            }

                            if (!rawSourceStream) return "FALLBACK_NATIVE";

                            // Clone tracks so recording reads passively from WebRTC receiver buffer with 0% side effect on live <video> playback
                            const vTracks = rawSourceStream.getVideoTracks ? rawSourceStream.getVideoTracks() : [];
                            if (!vTracks || vTracks.length === 0) return "FALLBACK_NATIVE";
                            const clonedVideoTrack = (typeof vTracks[0].clone === 'function') ? vTracks[0].clone() : vTracks[0];
                            if (clonedVideoTrack !== vTracks[0]) activeClonedTracks.push(clonedVideoTrack);

                            // Comprehensive Live Game Audio Track Finder
                            let rawAudioTrack = window.__findLiveGameAudioTrack();
                            if (!rawAudioTrack && rawSourceStream.getAudioTracks) {
                                const aTracks = rawSourceStream.getAudioTracks();
                                if (aTracks && aTracks.length > 0 && aTracks[0].readyState === 'live') {
                                    rawAudioTrack = aTracks[0];
                                }
                            }

                            let clonedAudioTrack = null;
                            if (rawAudioTrack) {
                                try {
                                    clonedAudioTrack = (typeof rawAudioTrack.clone === 'function') ? rawAudioTrack.clone() : rawAudioTrack;
                                    if (clonedAudioTrack !== rawAudioTrack) activeClonedTracks.push(clonedAudioTrack);
                                } catch(e) {
                                    clonedAudioTrack = rawAudioTrack;
                                }
                            }

                            const streamWithAudio = clonedAudioTrack
                                ? new MediaStream([clonedVideoTrack, clonedAudioTrack])
                                : null;
                            const streamVideoOnly = new MediaStream([clonedVideoTrack]);

                            // Strictly separate audio-capable MIME types from video-only MIME types so audio is NEVER stripped
                            const mimeCandidatesWithAudio = [
                                'video/mp4;codecs=avc1.42E01E,mp4a.40.2',
                                'video/mp4;codecs=avc1,mp4a.40.2',
                                'video/mp4;codecs=h264,aac',
                                'video/mp4;codecs=avc1,opus',
                                'video/mp4',
                                'video/webm;codecs=h264,opus',
                                'video/webm;codecs=vp8,opus',
                                'video/webm;codecs=vp9,opus',
                                'video/webm',
                                ''
                            ];
                            const mimeCandidatesVideoOnly = [
                                'video/mp4;codecs=avc1.42E01E',
                                'video/mp4;codecs=avc1',
                                'video/mp4',
                                'video/webm;codecs=h264',
                                'video/webm;codecs=vp8',
                                'video/webm',
                                ''
                            ];

                            const attempts = streamWithAudio
                                ? [
                                    { stream: streamWithAudio, mimes: mimeCandidatesWithAudio },
                                    { stream: streamVideoOnly, mimes: mimeCandidatesVideoOnly }
                                  ]
                                : [
                                    { stream: streamVideoOnly, mimes: mimeCandidatesVideoOnly }
                                  ];

                            let recorder = null;
                            let actualMime = 'video/mp4';

                            outerLoop:
                            for (let aIdx = 0; aIdx < attempts.length; aIdx++) {
                                const targetStream = attempts[aIdx].stream;
                                const mimes = attempts[aIdx].mimes;
                                for (let mIdx = 0; mIdx < mimes.length; mIdx++) {
                                    const candidateMime = mimes[mIdx];
                                    if (candidateMime && MediaRecorder.isTypeSupported && !MediaRecorder.isTypeSupported(candidateMime)) {
                                        continue;
                                    }
                                    try {
                                        const opts = {
                                            videoBitsPerSecond: bitrateBps || 4500000,
                                            audioBitsPerSecond: 128000
                                        };
                                        if (candidateMime) opts.mimeType = candidateMime;
                                        const testRec = new MediaRecorder(targetStream, opts);
                                        actualMime = testRec.mimeType || candidateMime || 'video/mp4';
                                        testRec.ondataavailable = function(evt) {
                                            if (!evt || !evt.data || evt.data.size === 0) return;
                                            const isFinal = (testRec.state === 'inactive');
                                            const reader = new FileReader();
                                            reader.onloadend = function() {
                                                if (reader.result && window.CloudPlayBridge && window.CloudPlayBridge.onScreenRecordChunk) {
                                                    window.CloudPlayBridge.onScreenRecordChunk(reader.result, isFinal, actualMime);
                                                }
                                            };
                                            reader.readAsDataURL(evt.data);
                                        };
                                        testRec.onstop = function() {
                                            cleanupClonedRecordingTracks();
                                            setTimeout(function() {
                                                if (window.CloudPlayBridge && window.CloudPlayBridge.onScreenRecordChunk) {
                                                    window.CloudPlayBridge.onScreenRecordChunk("", true, actualMime);
                                                }
                                            }, 180);
                                        };
                                        // 2000ms timeslice cuts IPC overhead in half for zero micro-stutter
                                        testRec.start(2000);
                                        recorder = testRec;
                                        break outerLoop;
                                    } catch (tryErr) {
                                        // Continue to next codec/stream candidate
                                    }
                                }
                            }

                            if (!recorder) {
                                cleanupClonedRecordingTracks();
                                return "FALLBACK_NATIVE";
                            }

                            activeMediaRecorder = recorder;
                            return "DIRECT_STREAM:" + actualMime;
                        } catch (err) {
                            cleanupClonedRecordingTracks();
                            return "FALLBACK_NATIVE";
                        }
                    };

                    window.__stopZeroLagStreamRecorder = function() {
                        try {
                            window.__stopLiveAudioPcmTap();
                        } catch (e) {}
                        try {
                            if (activeMediaRecorder && activeMediaRecorder.state !== 'inactive') {
                                activeMediaRecorder.stop();
                            } else {
                                cleanupClonedRecordingTracks();
                            }
                            activeMediaRecorder = null;
                        } catch (e) {
                            cleanupClonedRecordingTracks();
                        }
                    };

                    window.__toggleClarityBoost($clarityBoost);
                    window.__applyGpuAndRenderScaleCss();
                    window.__applyVideoAspectAndColorCss();
                    if ($lowEndDeviceMode && window.__pauseTranslator) {
                        window.__pauseTranslator();
                    }
                })();

                // ==========================================
                // 8. Dedicated Xbox Cloud Vietnamese Translator
                // ==========================================
                $translatorScript
            """.trimIndent().also { built ->
                lastInjectionCacheKey = cacheKey
                lastInjectionScript = built
            }
        }

        /**
         * Kịch bản đồng bộ siêu nhẹ (~600 byte) dùng khi DOCUMENT_START_SCRIPT đã gắn sẵn,
         * tránh gửi lại & phân tích lại ~250 KB mã nguồn chính trong mỗi sự kiện onPageStarted.
         */
        fun getLiveStateSyncScript(
            clarityBoost: Boolean,
            clarityPreset: String = "BALANCED",
            targetCountry: String = "JP",
            targetIp: String = "",
            userLocale: String = "en-US",
            xcloudTranslate: Boolean = true,
            preserveTitles: Boolean = true,
            bilingualMode: Boolean = false,
            hideStreamStats: Boolean = true,
            cellularMode: String = "saver",
            networkTuningMode: String = "auto",
            speedFirstPriority: Boolean = true,
            effectiveBitrateMbps: Int = 8,
            lowEndDeviceMode: Boolean = false,
            virtualGamepadEnabled: Boolean = false,
            renderScaleFactor: Float = 1.0f,
            fpsCap: Int = 60,
            gpuLoadReduction: Boolean = true,
            isCellular: Boolean = false,
            targetAzureEndpoint: String = "",
            bypassEnabled: Boolean = true,
            autoExitPreviewAllowed: Boolean = true,
            preferLowLatencyDecode: Boolean = true
        ): String {
            val currentConfig = com.example.data.SettingsRepository.config.value
            val isEnglishUi = currentConfig.isEnglishUI()
            val autoExitPreviewEnabled = autoExitPreviewAllowed &&
                currentConfig.autoExitPreviewHandlerEnabled &&
                currentConfig.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC
            val nativeGyroAllowed = currentConfig.gyroEnabled &&
                currentConfig.gyroMode == com.example.data.GyroControlMode.GAME_NATIVE
            val safeTargetCountry = org.json.JSONObject.quote(targetCountry.trim().uppercase())
            val safeTargetIp = org.json.JSONObject.quote(if (bypassEnabled) targetIp.trim() else "")
            val safeAzureEndpoint = org.json.JSONObject.quote(targetAzureEndpoint.trim())
            val safeLocale = org.json.JSONObject.quote(userLocale)
            val safePreset = org.json.JSONObject.quote(if (clarityBoost) clarityPreset else "OFF")
            val safeCellMode = org.json.JSONObject.quote(cellularMode)
            val safeTuneMode = org.json.JSONObject.quote(networkTuningMode)
            val initPhysConfJson = runCatching {
                val physMapJson = org.json.JSONObject().apply {
                    com.example.data.SettingsRepository.parsePhysicalButtonMap(currentConfig.physicalGamepadButtonMap).forEach { (k, v) ->
                        put(k.toString(), v)
                    }
                }.toString()
                org.json.JSONObject().apply {
                    put("buttonMap", org.json.JSONObject(physMapJson))
                    put("leftInner", currentConfig.physLeftStickInnerDeadzone.toDouble())
                    put("leftOuter", currentConfig.physLeftStickOuterDeadzone.toDouble())
                    put("rightInner", currentConfig.physRightStickInnerDeadzone.toDouble())
                    put("rightOuter", currentConfig.physRightStickOuterDeadzone.toDouble())
                    put("shortcutsEnabled", currentConfig.controllerShortcutsEnabled)
                    put("shortcutStatsBtn", currentConfig.shortcutToggleStatsButton)
                    put("shortcutVpadBtn", currentConfig.shortcutToggleVirtualPadButton)
                    put("shortcutRecBtn", currentConfig.shortcutToggleRecordingButton)
                }.toString()
            }.getOrDefault("{}")
            return "(function(){window.__cloudPlayIsEnglishUi=$isEnglishUi;if(!window.__cloudPlayInjected)return;" +
                "if(window.__updateRegionAndLocale)window.__updateRegionAndLocale({country:$safeTargetCountry,ip:$safeTargetIp,azureEndpoint:$safeAzureEndpoint,bypassEnabled:$bypassEnabled,locale:$safeLocale});" +
                "if(window.__setClarityPreset)window.__setClarityPreset($safePreset);" +
                "if(window.__toggleClarityBoost)window.__toggleClarityBoost($clarityBoost);" +
                "if(window.__toggleXCloudTranslation)window.__toggleXCloudTranslation($xcloudTranslate);" +
                "if(window.__setXCloudTranslationConfig)window.__setXCloudTranslationConfig({preserveTitles:$preserveTitles,bilingual:$bilingualMode,hideStats:$hideStreamStats});" +
                "if(window.__toggleStreamStatsOverlay)window.__toggleStreamStatsOverlay($hideStreamStats);" +
                "if(window.__updateNetworkProfile)window.__updateNetworkProfile({cellularMode:$safeCellMode,networkTuningMode:$safeTuneMode,speedFirst:$speedFirstPriority,targetBitrate:$effectiveBitrateMbps,lowEndDeviceMode:$lowEndDeviceMode,isCellular:$isCellular,preferLowLatencyDecode:$preferLowLatencyDecode});" +
                "if(window.__updateGraphicsTuning)window.__updateGraphicsTuning({renderScale:$renderScaleFactor,fpsCap:$fpsCap,gpuLoadReduction:$gpuLoadReduction,lowEndDeviceMode:$lowEndDeviceMode});" +
                "if(window.__setVirtualGamepadEnabled)window.__setVirtualGamepadEnabled($virtualGamepadEnabled);" +
                "if(window.__setAutoExitPreviewEnabled)window.__setAutoExitPreviewEnabled($autoExitPreviewEnabled);" +
                "if(window.__setNativeGyroAllowed)window.__setNativeGyroAllowed($nativeGyroAllowed);" +
                "if(window.__updatePhysicalControllerConfig)window.__updatePhysicalControllerConfig($initPhysConfJson);" +
                "if($lowEndDeviceMode&&window.__pauseTranslator)window.__pauseTranslator();})();"
        }
    }

    private fun isCallerTrusted(): Boolean {
        val url = currentNavigatedUrl
        if (url.isNullOrBlank()) return false
        return isXboxHost(url)
    }

    @JavascriptInterface
    fun onScreenRecordChunk(base64Data: String?, isLastChunk: Boolean, mimeType: String?) {
        if (!isCallerTrusted()) return
        ZeroLagScreenRecorder.onWebStreamChunkReceived(base64Data ?: "", isLastChunk, mimeType)
    }

    @JavascriptInterface
    fun onScreenRecordAudioPcm(base64Pcm: String?, sampleRate: Int, channels: Int) {
        if (!isCallerTrusted()) return
        ZeroLagScreenRecorder.onWebAudioPcmReceived(base64Pcm ?: "", sampleRate, channels)
    }

    @JavascriptInterface
    fun onTranslationStatus(enabled: Boolean, count: Int) {
        if (!isCallerTrusted()) return
        val current = _translationInfo.value
        if (current.isEnabled == enabled && current.translatedCount == count) return
        _translationInfo.value = TranslationInfo(isEnabled = enabled, translatedCount = count)
    }

    @JavascriptInterface
    fun onGameLaunchInitiated(gameTitle: String?) {
        if (!isCallerTrusted()) return
        Log.d(TAG, "Game launch detected: $gameTitle")
        val cleanTitle = gameTitle?.takeIf { it.isNotBlank() } ?: "Xbox Game"
        com.example.data.AppLogger.info("STREAM", "Game launch: $cleanTitle")
        controller.onGameLaunchInitiated(cleanTitle)
    }

    @JavascriptInterface
    fun onWebGameDetected(jsonStr: String?) {
        if (!isCallerTrusted() || jsonStr.isNullOrBlank()) return
        try {
            val obj = JSONObject(jsonStr)
            val title = obj.optString("title", "").takeIf { it.isNotBlank() }
            val url = obj.optString("url", "").trim()
            val imageUrl = obj.optString("imageUrl", "").takeIf { it.isNotBlank() }
            val supportsTouch = if (obj.has("supportsTouch")) obj.optBoolean("supportsTouch", true) else null
            val isLaunch = obj.optBoolean("isLaunch", false)
            controller.onWebGameMetadataDetected(
                title = title,
                url = url,
                imageUrl = imageUrl,
                supportsTouch = supportsTouch,
                isLaunch = isLaunch
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse onWebGameDetected: ${e.message}")
            com.example.data.AppLogger.error(
                "BRIDGE",
                "Web game metadata parse err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    @JavascriptInterface
    fun onCatalogCardsDiscovered(jsonArrayStr: String?) {
        if (!isCallerTrusted() || jsonArrayStr.isNullOrBlank()) return
        com.example.data.GameLibraryRepository.ingestDiscoveredWebGames(jsonArrayStr)
    }

    @JavascriptInterface
    fun onXboxProfileDetected(jsonStr: String?) {
        if (!isCallerTrusted() || jsonStr.isNullOrBlank()) return
        try {
            val obj = JSONObject(jsonStr)
            val gamertag = obj.optString("gamertag", "").takeIf { it.isNotBlank() }
            val avatarUrl = obj.optString("avatarUrl", "").takeIf { it.isNotBlank() }
            val tier = obj.optString("tier", "").takeIf { it.isNotBlank() }
            com.example.data.GameLibraryRepository.onXboxProfileSynced(gamertag, avatarUrl, tier)
        } catch (e: Exception) {
            com.example.data.AppLogger.error(
                "BRIDGE",
                "Xbox profile sync err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    @JavascriptInterface
    fun onXboxJumpBackInDetected(jsonArrayStr: String?) {
        if (!isCallerTrusted() || jsonArrayStr.isNullOrBlank()) return
        com.example.data.GameLibraryRepository.onXboxJumpBackInSynced(jsonArrayStr)
    }

    @JavascriptInterface
    fun onStreamConnected(detail: String?) {
        if (!isCallerTrusted()) return
        Log.d(TAG, "Stream established: $detail — activating low-latency lock & pausing DOM translator")
        com.example.data.AppLogger.success(
            "STREAM",
            "WebRTC connected (${detail ?: "connected"})"
        )
        NetworkOptimizer.setStreamActive(true)
        controller.onStreamConnected()
        scope.launch(Dispatchers.Main) {
            webViewRef?.get()?.evaluateJavascript(
                "if (window.__pauseTranslator) window.__pauseTranslator();",
                null
            )
        }
    }

    @JavascriptInterface
    fun onStreamDisconnected(detail: String?) {
        if (!isCallerTrusted()) return
        Log.d(TAG, "Stream ended: $detail — releasing low-latency lock & resuming DOM translator if allowed")
        com.example.data.AppLogger.info(
            "STREAM",
            "WebRTC disconnected (${detail ?: "disconnected"})"
        )
        NetworkOptimizer.setStreamActive(false)
        controller.onStreamDisconnected()
        scope.launch(Dispatchers.Main) {
            val cfg = com.example.data.SettingsRepository.config.value
            if (!cfg.lowEndDeviceMode && cfg.isEffectiveTranslateEnabled()) {
                webViewRef?.get()?.evaluateJavascript(
                    "if (window.__resumeTranslator) window.__resumeTranslator();",
                    null
                )
            }
        }
    }

    @JavascriptInterface
    fun onUrlChanged(url: String?) {
        if (!isCallerTrusted()) return
        url?.let { targetUrl ->
            if (isTrustedHost(targetUrl)) {
                currentNavigatedUrl = targetUrl
            }
            controller.onUrlChanged(targetUrl)
            if (!targetUrl.contains("/launch/") && isXboxHost(targetUrl)) {
                scope.launch(Dispatchers.Main) {
                    val cfg = com.example.data.SettingsRepository.config.value
                    if (!cfg.lowEndDeviceMode && cfg.isEffectiveTranslateEnabled()) {
                        webViewRef?.get()?.evaluateJavascript(
                            "if (window.__resumeTranslator) window.__resumeTranslator();",
                            null
                        )
                    }
                }
            }
        }
    }

    @JavascriptInterface
    fun onRegionBypassed(info: String?) {
        if (!isCallerTrusted()) return
        Log.d(TAG, "Region bypassed: $info")
        VpnManager.onRegionBypassed(info ?: "")
    }

    @JavascriptInterface
    fun onRegionUnlockSignal(signal: String?) {
        if (!isCallerTrusted()) return
        val rawTrimmed = signal?.trim() ?: return
        val parts = rawTrimmed.split("|")
        val cleanSignal = parts.firstOrNull()?.trim()?.uppercase() ?: return
        if (cleanSignal.startsWith("EXIT_PREVIEW_") || cleanSignal.startsWith("ENTER_PREVIEW_")) {
            Log.d(TAG, "Preview UI switch signal: $rawTrimmed")
            scope.launch(Dispatchers.Main) {
                exitPreviewSignalListener?.invoke(rawTrimmed)
            }
            return
        }
        val source = parts.getOrNull(1)?.trim().orEmpty()
        val pageHost = parts.getOrNull(2)?.trim().orEmpty()
        val uiHint = parts.getOrNull(3)?.trim().orEmpty()
        val hasAuthHeader = when (parts.getOrNull(4)?.trim()?.uppercase()) {
            "AUTH=1" -> true
            "AUTH=0" -> false
            else -> null
        }
        Log.d(TAG, "Region unlock signal: $cleanSignal src=$source host=$pageHost ui=$uiHint auth=$hasAuthHeader")
        VpnManager.onUnlockSignalReceived(
            signal = cleanSignal,
            source = source,
            pageHost = pageHost,
            uiHint = uiHint,
            hasAuthHeader = hasAuthHeader
        )
    }

    @JavascriptInterface
    fun confirmSwitchBestServer() {
        if (!isCallerTrusted()) return
        scope.launch(Dispatchers.Main) {
            val wv = webViewRef?.get()
            val nextServer = VpnManager.confirmSwitchToNextBestServer(wv?.context)
            if (nextServer != null && wv != null) {
                val locale = com.example.data.SettingsRepository.config.value.getEffectiveLocale()
                val safeCountry = JSONObject.quote(nextServer.countryCode)
                val safeIp = JSONObject.quote(nextServer.ip)
                val safeAzure = JSONObject.quote(nextServer.azureEndpoint)
                val safeLocale = JSONObject.quote(locale)
                wv.evaluateJavascript(
                    "window.__lastUnlockSignal = null; if (window.__updateRegionAndLocale) window.__updateRegionAndLocale({ country: $safeCountry, ip: $safeIp, azureEndpoint: $safeAzure, bypassEnabled: true, locale: $safeLocale }); location.reload();",
                    null
                )
            }
        }
    }

    @JavascriptInterface
    fun dismissUnlockFailPrompt() {
        if (!isCallerTrusted()) return
        VpnManager.dismissUnlockFailPrompt()
    }

    @JavascriptInterface
    fun onWebViewIpDetected(jsonStr: String?) {
        if (!isCallerTrusted()) return
        if (jsonStr.isNullOrBlank()) return
        try {
            val json = JSONObject(jsonStr)
            val ip = json.optString("ip", "")
            val countryCode = json.optString("country", json.optString("country_code", "JP")).uppercase()
            val countryName = json.optString("country_name", json.optString("country", "Japan"))
            val city = json.optString("city", "")
            if (ip.isNotBlank()) {
                VpnManager.onWebViewIpDetected(ip, countryCode, countryName, city)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse onWebViewIpDetected JSON: ${e.message}")
            com.example.data.AppLogger.error(
                "BRIDGE",
                "WebView IP parse err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    @JavascriptInterface
    fun onStreamTelemetry(telemetryJson: String?) {
        if (!isCallerTrusted()) return
        NetworkOptimizer.onTelemetryReceived(telemetryJson)
    }

    @JavascriptInterface
    fun onLatencyDiagnostic(diagJson: String?) {
        if (!isCallerTrusted() || diagJson.isNullOrBlank()) return
        try {
            val j = JSONObject(diagJson)
            val rvfc = j.optJSONObject("rvfc")
            val rvfcStr = if (rvfc != null) {
                "r2p=${rvfc.optDouble("r2p", -1.0)} p2e=${rvfc.optDouble("p2e", -1.0)} pd=${rvfc.optDouble("pd", -1.0)}"
            } else {
                "none"
            }
            val clr = j.optJSONObject("clrHint")
            val clrStr = if (clr != null) {
                " cleared(${clr.optString("kind")}:p=${clr.opt("prevPlayout")},t=${clr.opt("prevTarget")})"
            } else {
                ""
            }
            val msg = "LATENCY_DIAG jb=${j.optDouble("jbMs")}ms tgt=${j.optDouble("jbTgtMs")}ms min=${j.optDouble("jbMinMs")}ms " +
                "audJb=${j.optDouble("audJbMs")}ms decRaw=${j.optDouble("decRawMs")}ms proc=${j.optDouble("procMs")}ms asm=${j.optDouble("asmMs")}ms " +
                "rtt=${j.optInt("rttMs")}ms jit=${j.optInt("jitMs")}ms fps=${j.optInt("fps")} " +
                "dec=${j.optString("decImpl").ifBlank { "?" }} codec=${j.optString("codec").ifBlank { "?" }} " +
                "dNack=${j.optInt("dNack")} dPli=${j.optInt("dPli")} dKf=${j.optInt("dKf")} dFrz=${j.optInt("dFrz")} dDrp=${j.optInt("dDrp")} " +
                "inFlight=${j.optInt("inFlight")} rxHint=${j.opt("rxHint")} rxTgt=${j.opt("rxTgt")} cssFlt=${j.optInt("cssFlt")} rvfc=[$rvfcStr]$clrStr"
            com.example.data.AppLogger.info("PERF", msg)
        } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun onClarityAutoDisabled(decodeTimeStr: String?) {
        if (!isCallerTrusted()) return
        val currentCfg = com.example.data.SettingsRepository.config.value
        val wasActive = currentCfg.clarityBoostEnabled && currentCfg.clarityPreset != com.example.data.ClarityPreset.OFF
        if (wasActive) {
            com.example.data.AppLogger.warn(
                "STREAM",
                "Auto-disabled Clarity Boost: high decode (${decodeTimeStr ?: ">12"}ms)"
            )
        }
        com.example.data.SettingsRepository.updateClarityPreset(com.example.data.ClarityPreset.OFF)
        com.example.data.SettingsRepository.updateClarityBoost(false)
        scope.launch(Dispatchers.Main) {
            webViewRef?.get()?.evaluateJavascript(
                "window.__clarityBoostActive = false; window.__highDecodeStreakForClarity = 0; if (window.__setClarityPreset) window.__setClarityPreset('OFF');",
                null
            )
            if (!wasActive) return@launch
            controller.onClarityBoostAutoDisabled()
        }
    }

    @JavascriptInterface
    fun requestSmartTranslate(rawText: String?, callbackId: String?, isBilingual: Boolean) {
        if (!isCallerTrusted()) return
        if (NetworkOptimizer.status.value.isLowLatencyStreamActive) return
        if (rawText.isNullOrBlank() || callbackId.isNullOrBlank()) return
        val cfg = com.example.data.SettingsRepository.config.value
        if (!cfg.isEffectiveTranslateEnabled()) return
        val targetLang = cfg.getTargetTranslateLanguageCode()
        scope.launch(Dispatchers.IO) {
            if (NetworkOptimizer.status.value.isLowLatencyStreamActive) return@launch
            val translated = GoogleGamingTranslator.translate(rawText, targetLang, isBilingual)
            withContext(Dispatchers.Main) {
                val escapedText = JSONObject.quote(translated)
                webViewRef?.get()?.evaluateJavascript(
                    "if (window.__onSmartTranslateResult) window.__onSmartTranslateResult('$callbackId', $escapedText);",
                    null
                )
            }
        }
    }

    @JavascriptInterface
    fun requestBatchTranslate(jsonTexts: String?, batchId: String?, isBilingual: Boolean) {
        if (!isCallerTrusted()) return
        if (NetworkOptimizer.status.value.isLowLatencyStreamActive) return
        if (jsonTexts.isNullOrBlank() || batchId.isNullOrBlank()) return
        val cfg = com.example.data.SettingsRepository.config.value
        if (!cfg.isEffectiveTranslateEnabled()) return
        val targetLang = cfg.getTargetTranslateLanguageCode()
        scope.launch(Dispatchers.IO) {
            try {
                if (NetworkOptimizer.status.value.isLowLatencyStreamActive) return@launch
                val array = org.json.JSONArray(jsonTexts)
                val list = mutableListOf<String>()
                for (i in 0 until array.length()) {
                    list.add(array.getString(i))
                }
                // Use chunked batch translation to minimize HTTPS round-trips
                val translatedMap = GoogleGamingTranslator.translateBatch(list, targetLang, isBilingual)
                val resultMap = org.json.JSONObject()
                for ((orig, translated) in translatedMap) {
                    resultMap.put(orig, translated)
                }
                withContext(Dispatchers.Main) {
                    webViewRef?.get()?.evaluateJavascript(
                        "if (window.__onBatchTranslateResult) window.__onBatchTranslateResult('$batchId', ${resultMap.toString()});",
                        null
                    )
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Error in requestBatchTranslate", e)
                com.example.data.AppLogger.error(
                    "BRIDGE",
                    "Batch translate err: ${com.example.data.AppLogger.shortThrowable(e)}"
                )
            }
        }
    }

    @JavascriptInterface
    fun onGameRumble(durationMs: Int, strongMag: Float, weakMag: Float) {
        if (!isCallerTrusted()) return
        controller.onGameRumbleRequested(durationMs, strongMag, weakMag)
    }

    @JavascriptInterface
    fun onControllerShortcut(actionId: String?) {
        if (!isCallerTrusted() || actionId.isNullOrBlank()) return
        controller.onControllerShortcutTriggered(actionId.trim())
    }

    @JavascriptInterface
    fun onNativeGyroSupportChanged(supported: Boolean) {
        if (!isCallerTrusted()) return
        _nativeGyroSupported.value = supported
    }

    @JavascriptInterface
    fun log(msg: String?) {
        if (!isCallerTrusted()) return
        Log.d("XboxBridgeJS", msg ?: "")
    }
}


