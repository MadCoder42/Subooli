package com.subooli.app.ui.components

import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.subooli.app.engine.SubtitleCanvasRenderer
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.AspectRatioMode
import com.subooli.app.model.SubtitleCue
import com.subooli.app.model.SubtitleStyle
import com.subooli.app.model.VideoFitMode
import com.subooli.app.ui.theme.LocalSubooliColors
import com.subooli.app.viewmodel.SeekEvent
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SPEED_OPTIONS = listOf(0.75f, 1f, 1.25f, 1.5f)
private const val FULLSCREEN_AUTOHIDE_MS = 3000L

private fun formatStageTime(sec: Double): String {
    val safe = max(0.0, if (sec.isFinite()) sec else 0.0)
    val mins = (safe / 60.0).toInt()
    val secs = (safe % 60.0).toInt()
    val tenths = ((safe - safe.toInt()) * 10.0).toInt().coerceIn(0, 9)
    return String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
}

@OptIn(UnstableApi::class)
@Composable
fun VideoStage(
    language: AppLanguage,
    videoUri: Uri?,
    videoFileName: String?,
    videoDurationSec: Double,
    cues: List<SubtitleCue>,
    style: SubtitleStyle,
    aspectRatio: AspectRatioMode,
    fitMode: VideoFitMode,
    showSafeZone: Boolean,
    isFullscreen: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    seekEvent: SeekEvent?,
    resolveTypeface: (String, Int) -> Typeface,
    onVideoSelected: (Uri) -> Unit,
    onFitModeChange: (VideoFitMode) -> Unit,
    onToggleSafeZone: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPositionChange: (Float, Float) -> Unit,
    onPlaybackTimeChanged: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSubooliColors.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val isFa = language == AppLanguage.FA

    // Keep latest callbacks/values for pointerInput & animation loops
    val latestStyle by rememberUpdatedState(style)
    val latestCues by rememberUpdatedState(cues)
    val latestOnPositionChange by rememberUpdatedState(onPositionChange)
    val latestOnTimeChanged by rememberUpdatedState(onPlaybackTimeChanged)
    val latestIsFullscreen by rememberUpdatedState(isFullscreen)

    // Native Android Photo Picker for videos
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onVideoSelected(uri)
    }

    fun launchVideoPicker() {
        videoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    // Native ExoPlayer instance
    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var speedIndex by remember { mutableIntStateOf(1) } // 1.0x
    val playbackSpeed = SPEED_OPTIONS[speedIndex]

    // High-frequency playback clock read only inside Canvas & scrubber
    var currentTimeSec by remember { mutableDoubleStateOf(0.0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionSec by remember { mutableFloatStateOf(0f) }

    // Dragging state & strict subtitle bounds
    val lastBoundsRef = remember { arrayOfNulls<RectF>(1) }
    var isDraggingSub by remember { mutableStateOf(false) }
    var snapCenterX by remember { mutableStateOf(false) }
    var snapCenterY by remember { mutableStateOf(false) }

    // Fullscreen floating playback bar auto-hide
    var fsControlsVisible by remember { mutableStateOf(true) }
    var fsInteractionTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(isFullscreen, isPlaying, fsControlsVisible, fsInteractionTick) {
        if (!isFullscreen) {
            fsControlsVisible = true
            return@LaunchedEffect
        }
        if (!isPlaying) {
            fsControlsVisible = true
            return@LaunchedEffect
        }
        if (fsControlsVisible) {
            delay(FULLSCREEN_AUTOHIDE_MS)
            fsControlsVisible = false
        }
    }

    // Load video into ExoPlayer when videoUri changes
    LaunchedEffect(videoUri) {
        if (videoUri != null) {
            exoPlayer.setMediaItem(MediaItem.fromUri(videoUri))
            exoPlayer.prepare()
            exoPlayer.seekTo(0L)
            exoPlayer.playWhenReady = false
            isPlaying = false
            currentTimeSec = 0.0
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            isPlaying = false
            currentTimeSec = 0.0
        }
    }

    // Listen for playback ended
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    exoPlayer.playWhenReady = false
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Sync play/pause, mute, speed to ExoPlayer
    LaunchedEffect(isPlaying, videoUri) {
        if (videoUri != null) {
            if (isPlaying && exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            }
            exoPlayer.playWhenReady = isPlaying
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    // External seek requests (from SubtitleEditorTab word tap, etc.)
    LaunchedEffect(seekEvent) {
        if (seekEvent != null && videoUri != null) {
            val effDur = if (videoDurationSec > 0.0) videoDurationSec else 0.0
            val clamped = seekEvent.timeSec.coerceIn(0.0, effDur)
            exoPlayer.seekTo((clamped * 1000.0).toLong())
            currentTimeSec = clamped
        }
    }

    // 60fps frame clock synced to ExoPlayer (idle when no video is loaded)
    LaunchedEffect(videoUri, isPlaying, playbackSpeed, videoDurationSec) {
        if (videoUri == null) {
            currentTimeSec = 0.0
            return@LaunchedEffect
        }
        var lastNotifyMs = 0L
        var lastCueId: String? = null

        while (true) {
            withFrameMillis { frameMs ->
                val t = if (isScrubbing) scrubPositionSec.toDouble()
                else exoPlayer.currentPosition / 1000.0
                currentTimeSec = t

                val activeCueId = latestCues.firstOrNull { t >= it.start && t <= it.end }?.id
                if (activeCueId != lastCueId || (isPlaying && frameMs - lastNotifyMs >= 250L)) {
                    lastCueId = activeCueId
                    lastNotifyMs = frameMs
                    latestOnTimeChanged(t)
                }
            }
        }
    }

    val effectiveDuration = if (videoUri != null && videoDurationSec > 0.0) videoDurationSec else 0.0
    val targetRatio = if (aspectRatio == AspectRatioMode.PORTRAIT_9_16) 9f / 16f else 16f / 9f
    val touchPadPx = with(density) { 12.dp.toPx() }
    val dragThresholdPx = with(density) { 6.dp.toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (isFullscreen) Color.Black else colors.bgCanvas),
    ) {
        // Top Slim Stage Toolbar (hidden in Fullscreen; Undo/Redo right before Cover|Fit|Blur)
        if (!isFullscreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(colors.bgCanvas)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp))
                            .clickable { launchVideoPicker() }
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = if (videoUri != null) Icons.Rounded.Movie else Icons.Rounded.Upload,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (videoUri != null) {
                                if (isFa) "تغییر ویدیو" else "Change"
                            } else {
                                if (isFa) "آپلود ویدیو" else "Upload"
                            },
                            color = colors.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }

                // Trailing cluster: Undo/Redo -> Cover|Fit|Blur -> Safe Zone
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    // Connected Undo / Redo group
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(colors.bgElevated)
                                .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 28.dp, height = 30.dp)
                                    .alpha(if (canUndo) 1f else 0.35f)
                                    .clickable(enabled = canUndo, onClick = onUndo),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Undo,
                                    contentDescription = if (isFa) "بازگردانی" else "Undo",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(14.dp)
                                    .background(colors.borderSubtle),
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 28.dp, height = 30.dp)
                                    .alpha(if (canRedo) 1f else 0.35f)
                                    .clickable(enabled = canRedo, onClick = onRedo),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Redo,
                                    contentDescription = if (isFa) "انجام مجدد" else "Redo",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }

                    // Cover | Fit | Blur segmented mini control
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(colors.bgElevated)
                            .border(1.dp, colors.borderSubtle, RoundedCornerShape(7.dp))
                            .padding(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf(
                            Triple(VideoFitMode.COVER, "پر", "Cover"),
                            Triple(VideoFitMode.CONTAIN, "کامل", "Fit"),
                            Triple(VideoFitMode.BLUR, "تار", "Blur"),
                        ).forEach { (mode, fa, en) ->
                            val selected = fitMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (selected) colors.bgSurface else Color.Transparent)
                                    .clickable { onFitModeChange(mode) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isFa) fa else en,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }

                    // Safe Zone toggle
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (showSafeZone) colors.accentSoft else colors.bgElevated)
                            .border(
                                1.dp,
                                if (showSafeZone) colors.accent.copy(alpha = 0.45f) else colors.borderSubtle,
                                RoundedCornerShape(7.dp),
                            )
                            .clickable(onClick = onToggleSafeZone),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = if (isFa) "ناحیه امن" else "Safe Zone",
                            tint = if (showSafeZone) colors.accent else colors.textSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.borderSubtle)
        }

        // Video Preview Canvas + Optional Floating Fullscreen Bar
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(if (isFullscreen) Color.Black else colors.bgCanvas)
                .pointerInput(isFullscreen) {
                    if (isFullscreen) {
                        detectTapGestures {
                            fsControlsVisible = !fsControlsVisible
                            fsInteractionTick += 1
                        }
                    }
                },
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isFullscreen) 0.dp else 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                val availW = maxWidth
                val availH = maxHeight
                val (frameW, frameH) = if (availW / availH > targetRatio) {
                    (availH * targetRatio) to availH
                } else {
                    availW to (availW / targetRatio)
                }

                val frameShape = if (isFullscreen) RoundedCornerShape(0.dp) else RoundedCornerShape(12.dp)

                Box(
                    modifier = Modifier
                        .size(width = frameW, height = frameH)
                        .clip(frameShape)
                        .background(Color(0xFF0A0B0E))
                        .then(
                            if (isFullscreen) Modifier
                            else Modifier.border(1.dp, colors.borderStrong, frameShape)
                        ),
                ) {
                    // Layer 1: Native ExoPlayer GPU surface or Demo gradient backdrop
                    if (videoUri != null) {
                        if (fitMode == VideoFitMode.BLUR) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.radialGradient(
                                            colors = listOf(
                                                Color(0xFF222634),
                                                Color(0xFF0B0C11),
                                            )
                                        )
                                    )
                            )
                        }

                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    player = exoPlayer
                                }
                            },
                            update = { view ->
                                view.player = exoPlayer
                                view.resizeMode = when (fitMode) {
                                    VideoFitMode.COVER -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    VideoFitMode.CONTAIN, VideoFitMode.BLUR -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        // Clean empty studio stage with subtle upload prompt (no subtitles until video is loaded)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0xFF1A1D28),
                                            Color(0xFF11131B),
                                            Color(0xFF0A0B10),
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!isFullscreen) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                        .clickable { launchVideoPicker() }
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Upload,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = if (isFa) "انتخاب ویدیو" else "Select Video",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    // Layer 2: Transparent Hardware-Accelerated Subtitle Overlay Canvas (only when video is loaded)
                    if (videoUri != null) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (latestIsFullscreen) return@awaitEachGesture

                                        val bounds = lastBoundsRef[0] ?: return@awaitEachGesture
                                        val hit = down.position.x >= bounds.left - touchPadPx &&
                                            down.position.x <= bounds.right + touchPadPx &&
                                            down.position.y >= bounds.top - touchPadPx &&
                                            down.position.y <= bounds.bottom + touchPadPx
                                        if (!hit) return@awaitEachGesture

                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val startNx = down.position.x / w
                                        val startNy = down.position.y / h
                                        val dx = startNx - latestStyle.posX
                                        val dy = startNy - latestStyle.posY
                                        var activeDrag = false

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                            if (!change.pressed) break

                                            if (!activeDrag) {
                                                val dist = hypot(
                                                    change.position.x - down.position.x,
                                                    change.position.y - down.position.y,
                                                )
                                                if (dist >= dragThresholdPx) {
                                                    activeDrag = true
                                                    isDraggingSub = true
                                                }
                                            }

                                            if (activeDrag) {
                                                change.consume()
                                                var nextX = (change.position.x / w - dx).coerceIn(0.1f, 0.9f)
                                                var nextY = (change.position.y / h - dy).coerceIn(0.08f, 0.92f)
                                                val sx = abs(nextX - 0.5f) < 0.024f
                                                val sy = abs(nextY - 0.5f) < 0.024f
                                                if (sx) nextX = 0.5f
                                                if (sy) nextY = 0.5f
                                                snapCenterX = sx
                                                snapCenterY = sy
                                                latestOnPositionChange(nextX, nextY)
                                            }
                                        }

                                        if (activeDrag) {
                                            isDraggingSub = false
                                            snapCenterX = false
                                            snapCenterY = false
                                        }
                                    }
                                },
                        ) {
                            val cw = size.width.roundToInt().coerceAtLeast(2)
                            val ch = size.height.roundToInt().coerceAtLeast(2)
                            drawIntoCanvas { composeCanvas ->
                                val rect = SubtitleCanvasRenderer.renderSubtitleOverlay(
                                    canvas = composeCanvas.nativeCanvas,
                                    cues = cues,
                                    currentTimeSec = currentTimeSec,
                                    style = style,
                                    width = cw,
                                    height = ch,
                                    typefaceResolver = resolveTypeface,
                                    showSafeZone = if (isFullscreen) false else showSafeZone,
                                    aspectRatio = aspectRatio,
                                    snapCenterX = if (isFullscreen) false else snapCenterX,
                                    snapCenterY = if (isFullscreen) false else snapCenterY,
                                )
                                lastBoundsRef[0] = rect
                            }
                        }
                    } else {
                        lastBoundsRef[0] = null
                    }

                    // Drag position coordinate pill
                    if (!isFullscreen && isDraggingSub) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "X ${(style.posX * 100).roundToInt()}% · Y ${(style.posY * 100).roundToInt()}%",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // Fullscreen Floating Auto-Hiding Playback Bar
            if (isFullscreen) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = fsControlsVisible,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                ) {
                    PlaybackControlBar(
                        isFa = isFa,
                        hasVideo = videoUri != null,
                        isFullscreen = true,
                        isPlaying = isPlaying,
                        isMuted = isMuted,
                        playbackSpeed = playbackSpeed,
                        currentTimeSec = if (isScrubbing) scrubPositionSec.toDouble() else currentTimeSec,
                        durationSec = effectiveDuration,
                        onTogglePlay = {
                            isPlaying = !isPlaying
                            fsInteractionTick += 1
                        },
                        onScrubChange = { pos ->
                            isScrubbing = true
                            scrubPositionSec = pos
                            fsInteractionTick += 1
                        },
                        onScrubFinished = {
                            isScrubbing = false
                            val clamped = scrubPositionSec.toDouble().coerceIn(0.0, effectiveDuration)
                            if (videoUri != null) exoPlayer.seekTo((clamped * 1000.0).toLong())
                            currentTimeSec = clamped
                            onPlaybackTimeChanged(clamped)
                            fsInteractionTick += 1
                        },
                        onCycleSpeed = {
                            speedIndex = (speedIndex + 1) % SPEED_OPTIONS.size
                            fsInteractionTick += 1
                        },
                        onToggleMute = {
                            isMuted = !isMuted
                            fsInteractionTick += 1
                        },
                        onToggleFullscreen = onToggleFullscreen,
                    )
                }
            }
        }

        // Docked Studio Playback Bar (when not in Fullscreen)
        if (!isFullscreen) {
            HorizontalDivider(color = colors.borderSubtle)
            PlaybackControlBar(
                isFa = isFa,
                hasVideo = videoUri != null,
                isFullscreen = false,
                isPlaying = isPlaying,
                isMuted = isMuted,
                playbackSpeed = playbackSpeed,
                currentTimeSec = if (isScrubbing) scrubPositionSec.toDouble() else currentTimeSec,
                durationSec = effectiveDuration,
                onTogglePlay = { isPlaying = !isPlaying },
                onScrubChange = { pos ->
                    isScrubbing = true
                    scrubPositionSec = pos
                },
                onScrubFinished = {
                    isScrubbing = false
                    val clamped = scrubPositionSec.toDouble().coerceIn(0.0, effectiveDuration)
                    if (videoUri != null) exoPlayer.seekTo((clamped * 1000.0).toLong())
                    currentTimeSec = clamped
                    onPlaybackTimeChanged(clamped)
                },
                onCycleSpeed = { speedIndex = (speedIndex + 1) % SPEED_OPTIONS.size },
                onToggleMute = { isMuted = !isMuted },
                onToggleFullscreen = onToggleFullscreen,
            )
        }
    }
}

@Composable
private fun PlaybackControlBar(
    isFa: Boolean,
    hasVideo: Boolean,
    isFullscreen: Boolean,
    isPlaying: Boolean,
    isMuted: Boolean,
    playbackSpeed: Float,
    currentTimeSec: Double,
    durationSec: Double,
    onTogglePlay: () -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val colors = LocalSubooliColors.current
    val sliderMax = max(0.1, durationSec).toFloat()

    val containerModifier = if (isFullscreen) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .clickable(enabled = false, onClick = {})
            .padding(horizontal = 12.dp, vertical = 8.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .background(colors.bgSurface)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    }

    val chipBg = if (isFullscreen) Color.White.copy(alpha = 0.12f) else colors.bgElevated
    val chipBorder = if (isFullscreen) Color.White.copy(alpha = 0.18f) else colors.borderSubtle
    val iconTint = if (isFullscreen) Color.White else colors.textSecondary
    val primaryText = if (isFullscreen) Color.White else colors.textPrimary
    val mutedText = if (isFullscreen) Color.White.copy(alpha = 0.65f) else colors.textSecondary

    Row(
        modifier = containerModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Play / Pause
        Box(
            modifier = Modifier
                .size(32.dp)
                .alpha(if (hasVideo) 1f else 0.4f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.accent)
                .clickable(enabled = hasVideo, onClick = onTogglePlay),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) (if (isFa) "توقف" else "Pause") else (if (isFa) "پخش" else "Play"),
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }

        // Timecode
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = "${formatStageTime(if (hasVideo) currentTimeSec else 0.0)} / ${formatStageTime(if (hasVideo) durationSec else 0.0)}",
                color = primaryText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }

        // Scrubber Slider
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Slider(
                value = if (hasVideo) currentTimeSec.toFloat().coerceIn(0f, sliderMax) else 0f,
                onValueChange = onScrubChange,
                onValueChangeFinished = onScrubFinished,
                enabled = hasVideo,
                valueRange = 0f..sliderMax,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = if (isFullscreen) Color.White.copy(alpha = 0.25f) else colors.bgHover,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp),
            )
        }

        // Playback Speed
        Box(
            modifier = Modifier
                .height(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(chipBg)
                .border(1.dp, chipBorder, RoundedCornerShape(7.dp))
                .clickable(onClick = onCycleSpeed)
                .padding(horizontal = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            val speedLabel = if (playbackSpeed == 1f) "1x" else "${playbackSpeed}x"
            Text(
                text = speedLabel,
                color = mutedText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Mute toggle
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(chipBg)
                .border(1.dp, chipBorder, RoundedCornerShape(7.dp))
                .clickable(onClick = onToggleMute),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                contentDescription = if (isMuted) "Unmute" else "Mute",
                tint = if (isMuted) colors.danger else iconTint,
                modifier = Modifier.size(15.dp),
            )
        }

        // Fullscreen toggle (ONLY in playback bar!)
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(chipBg)
                .border(1.dp, chipBorder, RoundedCornerShape(7.dp))
                .clickable(onClick = onToggleFullscreen),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = if (isFullscreen) {
                    if (isFa) "خروج از تمام‌صفحه" else "Exit fullscreen"
                } else {
                    if (isFa) "پیش‌نمایش تمام‌صفحه" else "Fullscreen preview"
                },
                tint = iconTint,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
