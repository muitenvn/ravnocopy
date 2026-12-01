package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AppLogger
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

private const val TV_TRANSITION_VIDEO_RAW_NAME = "ravno_tv_transition"

@Suppress("DiscouragedApi")
private fun resolveTvTransitionVideoResId(context: Context): Int =
    runCatching {
        context.resources.getIdentifier(TV_TRANSITION_VIDEO_RAW_NAME, "raw", context.packageName)
    }.getOrDefault(0)

/**
 * Checks whether the TV transition video can and should play:
 * - Skips when system Animator Duration Scale is disabled (0f).
 * - Skips silently if the raw video resource is missing or unreadable.
 */
fun shouldPlayTvTransitionVideo(context: Context): Boolean {
    val animatorScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    if (animatorScale <= 0f) {
        AppLogger.detail("UI", "TV transition video skipped: system animator_duration_scale=$animatorScale")
        return false
    }
    val videoResId = resolveTvTransitionVideoResId(context)
    val hasRawResource = videoResId != 0 && runCatching {
        context.resources.openRawResourceFd(videoResId)?.use { it.length > 0L } == true
    }.getOrDefault(false)
    if (!hasRawResource) {
        AppLogger.warn("UI", "TV transition video skipped: missing raw resource")
        return false
    }
    return true
}

/**
 * Fullscreen pure-black transition video overlay shown only after the user confirms
 * switching from Phone UI to TV UI.
 *
 * Uses built-in Android [MediaPlayer] + [TextureView] (zero extra dependencies):
 * - Fits video aspect ratio cleanly without distortion (letterbox/pillarbox on black).
 * - If device is rotating from portrait to landscape for TV UI, prepares MediaPlayer
 *   immediately and waits briefly (max 450ms) for landscape orientation to settle before
 *   starting playback to avoid mid-rotation frame glitching.
 * - Respects media volume, ringer silent/vibrate mode, and the optional
 *   [transitionSoundEnabled] toggle; uses transient ducking focus and abandons it immediately.
 * - Releases all MediaPlayer/Surface/AudioFocus resources deterministically on finish,
 *   skip, error, backgrounding, or watchdog timeout.
 */
@Composable
fun TvTransitionVideoOverlay(
    activity: Activity,
    isRealTvHardware: Boolean,
    transitionSoundEnabled: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnFinished by rememberUpdatedState(onFinished)

    val finishedGuard = remember { AtomicBoolean(false) }
    val playerHolder = remember { TvTransitionPlayerHolder() }

    val finishOnce: (String) -> Unit = remember {
        { reason ->
            if (finishedGuard.compareAndSet(false, true)) {
                AppLogger.detail("UI", "TV transition video finished ($reason)")
                playerHolder.release(context)
                latestOnFinished()
            }
        }
    }

    var videoAspectRatio by remember { mutableFloatStateOf(16f / 9f) }
    var isPrepared by remember { mutableStateOf(false) }
    var hasStartedPlayback by remember { mutableStateOf(false) }

    val isLandscapeNow = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp >= configuration.screenHeightDp
    var rotationSettled by remember { mutableStateOf(isRealTvHardware || isLandscapeNow) }

    LaunchedEffect(isLandscapeNow) {
        if (isLandscapeNow && !rotationSettled) {
            // Brief settle frame so surface dimensions finalize after config change
            delay(40L)
            rotationSettled = true
        }
    }

    // Fallback ceiling in case device rotation is locked / multi-window / square screen
    LaunchedEffect(Unit) {
        if (!rotationSettled) {
            delay(450L)
            rotationSettled = true
        }
    }

    // Watchdog timeout: video is ~4.6s; never allow a broken OEM decoder to stall the user
    LaunchedEffect(Unit) {
        delay(7_000L)
        finishOnce("watchdog-timeout")
    }

    // Start playback once MediaPlayer is prepared and rotation has settled
    LaunchedEffect(isPrepared, rotationSettled) {
        if (isPrepared && rotationSettled && !hasStartedPlayback && !finishedGuard.get()) {
            hasStartedPlayback = true
            val started = playerHolder.startPrepared(
                context = context,
                transitionSoundEnabled = transitionSoundEnabled
            )
            if (!started) {
                finishOnce("start-failed")
            }
        }
    }

    // Hide system bars during fullscreen transition video and restore cleanly on exit
    DisposableEffect(activity) {
        val window = activity.window
        val insetsController = runCatching {
            WindowCompat.getInsetsController(window, window.decorView)
        }.getOrNull()
        runCatching {
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            runCatching {
                insetsController?.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                insetsController?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Release immediately if app goes to background while video is playing
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                finishOnce("lifecycle-stop")
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerHolder.release(context)
        }
    }

    BackHandler(enabled = true) {
        finishOnce("back-handler")
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("tv_transition_video_overlay"),
        contentAlignment = Alignment.Center
    ) {
        val safeAspect = videoAspectRatio.coerceIn(0.5f, 3.0f)
        val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else safeAspect
        val videoModifier = if (containerRatio > safeAspect) {
            Modifier
                .fillMaxHeight()
                .aspectRatio(safeAspect)
        } else {
            Modifier
                .fillMaxWidth()
                .aspectRatio(safeAspect)
        }

        AndroidView(
            modifier = videoModifier,
            factory = { viewContext ->
                TextureView(viewContext).apply {
                    isOpaque = true
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            if (finishedGuard.get()) return
                            playerHolder.prepare(
                                context = viewContext,
                                surfaceTexture = surfaceTexture,
                                onVideoSize = { vw, vh ->
                                    if (vw > 0 && vh > 0) {
                                        videoAspectRatio = vw.toFloat() / vh.toFloat()
                                    }
                                },
                                onPrepared = {
                                    if (!finishedGuard.get()) {
                                        isPrepared = true
                                    }
                                },
                                onCompleted = {
                                    finishOnce("completed")
                                },
                                onError = { what, extra ->
                                    AppLogger.warn(
                                        "UI",
                                        "TV transition MediaPlayer error: what=$what extra=$extra"
                                    )
                                    finishOnce("player-error")
                                }
                            )
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) = Unit

                        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                            playerHolder.detachSurfaceOnly()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                    }
                }
            }
        )
    }
}

private class TvTransitionPlayerHolder {
    private val lock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasLegacyAudioFocus: Boolean = false
    private var released: Boolean = false

    fun prepare(
        context: Context,
        surfaceTexture: SurfaceTexture,
        onVideoSize: (Int, Int) -> Unit,
        onPrepared: () -> Unit,
        onCompleted: () -> Unit,
        onError: (Int, Int) -> Unit
    ) {
        synchronized(lock) {
            if (released || mediaPlayer != null) return
            val videoResId = resolveTvTransitionVideoResId(context)
            val afd = if (videoResId != 0) {
                runCatching {
                    context.resources.openRawResourceFd(videoResId)
                }.getOrNull()
            } else {
                null
            }
            if (afd == null) {
                onError(-1, -1)
                return
            }
            try {
                val newSurface = Surface(surfaceTexture)
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    setSurface(newSurface)
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    setVolume(0f, 0f)
                    setOnVideoSizeChangedListener { _, w, h -> onVideoSize(w, h) }
                    setOnPreparedListener { onPrepared() }
                    setOnCompletionListener { onCompleted() }
                    setOnErrorListener { _, what, extra ->
                        onError(what, extra)
                        true
                    }
                    prepareAsync()
                }
                surface = newSurface
                mediaPlayer = mp
            } catch (t: Throwable) {
                AppLogger.warn("UI", "TV transition prepare failed: ${AppLogger.shortThrowable(t)}")
                runCatching { surface?.release() }
                surface = null
                onError(-2, -1)
            } finally {
                runCatching { afd.close() }
            }
        }
    }

    fun startPrepared(context: Context, transitionSoundEnabled: Boolean): Boolean {
        synchronized(lock) {
            val mp = mediaPlayer ?: return false
            if (released) return false
            return try {
                val playSound = shouldPlayAudio(context, transitionSoundEnabled)
                if (playSound) {
                    requestTransientAudioFocus(context)
                    mp.setVolume(1f, 1f)
                } else {
                    mp.setVolume(0f, 0f)
                }
                mp.start()
                true
            } catch (t: Throwable) {
                AppLogger.warn("UI", "TV transition start failed: ${AppLogger.shortThrowable(t)}")
                false
            }
        }
    }

    fun detachSurfaceOnly() {
        synchronized(lock) {
            runCatching { mediaPlayer?.setSurface(null) }
            runCatching { surface?.release() }
            surface = null
        }
    }

    fun release(context: Context) {
        synchronized(lock) {
            released = true
            val mp = mediaPlayer
            mediaPlayer = null
            if (mp != null) {
                runCatching { mp.setOnPreparedListener(null) }
                runCatching { mp.setOnCompletionListener(null) }
                runCatching { mp.setOnErrorListener(null) }
                runCatching { mp.setOnVideoSizeChangedListener(null) }
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.setSurface(null) }
                runCatching { mp.reset() }
                runCatching { mp.release() }
            }
            val s = surface
            surface = null
            if (s != null) {
                runCatching { s.release() }
            }
            abandonAudioFocusLocked(context)
        }
    }

    private fun shouldPlayAudio(context: Context, transitionSoundEnabled: Boolean): Boolean {
        if (!transitionSoundEnabled) return false
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val ringerMode = runCatching { am.ringerMode }.getOrDefault(AudioManager.RINGER_MODE_NORMAL)
        if (ringerMode == AudioManager.RINGER_MODE_SILENT || ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
            return false
        }
        val mediaVol = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        return mediaVol > 0
    }

    private fun requestTransientAudioFocus(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { }
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                val granted = am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
                hasLegacyAudioFocus = (granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            }
        }
    }

    private fun abandonAudioFocusLocked(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest
                audioFocusRequest = null
                if (req != null) {
                    am.abandonAudioFocusRequest(req)
                }
            } else if (hasLegacyAudioFocus) {
                hasLegacyAudioFocus = false
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }
}
