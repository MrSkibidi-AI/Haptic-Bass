package com.enhancedbass.app.ui

import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.enhancedbass.app.data.AnalysisStatus
import com.enhancedbass.app.data.HapticClip
import com.enhancedbass.app.data.HapticLane
import com.enhancedbass.app.data.LibraryEntry
import com.enhancedbass.app.haptics.AutoLanes
import com.enhancedbass.app.haptics.BeatGrid
import com.enhancedbass.app.haptics.VibrationEnvelope
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val RULER_H = 22.dp
private val WAVE_TOP = 26.dp
private val WAVE_H = 42.dp
private val VIBE_GAP = 6.dp
private val VIBE_TOP = WAVE_TOP + WAVE_H + VIBE_GAP
private val VIBE_H = 28.dp
private val LANE_GAP = 8.dp
private val LANE_H = 40.dp
private val KICK_TOP = VIBE_TOP + VIBE_H + LANE_GAP
private val BASS_TOP = KICK_TOP + LANE_H + LANE_GAP
private val TIMELINE_H = BASS_TOP + LANE_H + 8.dp

private enum class DragMode { None, Move, TrimStart, TrimEnd, LoopStart, LoopEnd, Pan, Scrub }

private const val MAX_PX_PER_MS = 2.5f
private const val LOOP_MIN_GAP_MS = 1_000L
private const val LOOP_DEFAULT_MS = 8_000L

private class TimelineViewport {
    var startMs by mutableStateOf(0L)
    var pxPerMs by mutableStateOf(0f)
}

@Composable
fun EditorScreen(
    state: PlayerUiState,
    entry: LibraryEntry?,
    clips: List<HapticClip>,
    bpmOverride: Float?,
    autoKick: Boolean,
    autoBass: Boolean,
    loopStartMs: Long?,
    loopEndMs: Long?,
    looping: Boolean,
    bassGain: Float,
    kickGain: Float,
    kicksOnly: Boolean,
    tapLeadMs: Int,
    kickLengthMs: Int,
    kickDecayPercent: Int,
    onTogglePlayback: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onAddClip: (HapticLane, Boolean, Int) -> Unit,
    onSetLoopRange: (Long, Long) -> Unit,
    onSetLoopStart: () -> Unit,
    onSetLoopEnd: () -> Unit,
    onSetLooping: (Boolean) -> Unit,
    onUpdateClip: (HapticClip) -> Unit,
    onRemoveClip: (String) -> Unit,
    onClearProject: () -> Unit,
    onSetBpm: (Float?) -> Unit,
    onSetAutoKick: (Boolean) -> Unit,
    onSetAutoBass: (Boolean) -> Unit,
    onMakeAutoKicksEditable: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onOpenLibrary: () -> Unit,
    loadWaveform: suspend (String) -> ByteArray?,
    loadBeatGrid: suspend (String) -> BeatGrid?,
    loadVibrationEnvelope: suspend (String) -> VibrationEnvelope?,
    loadAutoLanes: suspend (String) -> AutoLanes?,
) {
    if (state.mediaId == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Filled.Timeline,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Text("Nothing to edit", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Pick a track first; the timeline edits the track that is loaded.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            OutlinedButton(onClick = onOpenLibrary) { Text("Browse library") }
        }
        return
    }

    val viewport = remember { TimelineViewport() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var dragPreview by remember { mutableStateOf<HapticClip?>(null) }
    var userPanned by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    var waveform by remember { mutableStateOf(ByteArray(0)) }
    var grid by remember { mutableStateOf<BeatGrid?>(null) }
    var vibe by remember { mutableStateOf<VibrationEnvelope?>(null) }
    var autoLanes by remember { mutableStateOf<AutoLanes?>(null) }
    var snapOn by remember { mutableStateOf(true) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var showEditAuto by remember { mutableStateOf(false) }

    LaunchedEffect(state.mediaId) {
        selectedId = null
        dragPreview = null
        userPanned = false
        viewport.startMs = 0L
        viewport.pxPerMs = 0f
    }
    LaunchedEffect(state.mediaId, entry?.status) {
        waveform = if (entry?.status == AnalysisStatus.Ready) {
            state.mediaId?.let { loadWaveform(it) } ?: ByteArray(0)
        } else {
            ByteArray(0)
        }
    }
    LaunchedEffect(state.mediaId, bpmOverride, entry?.status) {
        grid = if (entry?.status == AnalysisStatus.Ready) {
            state.mediaId?.let { loadBeatGrid(it) }
        } else {
            null
        }
    }
    LaunchedEffect(
        state.mediaId,
        entry?.status,
        clips,
        bpmOverride,
        autoKick,
        autoBass,
        bassGain,
        kickGain,
        kicksOnly,
        tapLeadMs,
        kickLengthMs,
        kickDecayPercent,
    ) {
        vibe = if (entry?.status == AnalysisStatus.Ready) {
            state.mediaId?.let { loadVibrationEnvelope(it) }
        } else {
            null
        }
    }
    LaunchedEffect(state.mediaId, entry?.status) {
        autoLanes = if (entry?.status == AnalysisStatus.Ready) {
            state.mediaId?.let { loadAutoLanes(it) }
        } else {
            null
        }
    }
    LaunchedEffect(state.mediaId, state.durationMs, canvasSize.width) {
        if (state.durationMs > 0 && canvasSize.width > 0 && viewport.pxPerMs <= 0f) {
            viewport.pxPerMs = canvasSize.width.toFloat() / state.durationMs
            viewport.startMs = 0L
        }
    }
    LaunchedEffect(state.isPlaying) {
        if (state.isPlaying) userPanned = false
    }
    LaunchedEffect(state.isPlaying, state.positionMs, canvasSize.width) {
        val scale = viewport.pxPerMs
        if (!state.isPlaying || userPanned || scale <= 0f || canvasSize.width == 0) {
            return@LaunchedEffect
        }
        val visibleMs = (canvasSize.width / scale).toLong()
        if (visibleMs <= 0) return@LaunchedEffect
        val position = state.positionMs
        if (position < viewport.startMs || position > viewport.startMs + visibleMs * 0.9) {
            viewport.startMs = (position - visibleMs * 0.1).toLong()
                .coerceIn(0, (state.durationMs - visibleMs).coerceAtLeast(0))
        }
    }

    val renderClips = remember(clips, dragPreview) {
        val preview = dragPreview
        if (preview == null) clips else clips.map { if (it.id == preview.id) preview else it }
    }
    val selected = renderClips.firstOrNull { it.id == selectedId }

    val density = LocalDensity.current
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelPaint = remember(textColor, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
    }
    val laneLabelPaint = remember(textColor, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor.toArgb()
            textSize = with(density) { 9.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val waveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val laneColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
    val kickColor = MaterialTheme.colorScheme.tertiary
    val bassColor = MaterialTheme.colorScheme.primary
    val selectedColor = MaterialTheme.colorScheme.onSurface
    val playheadColor = MaterialTheme.colorScheme.error
    val loopColor = Color(0xFFFFC107)
    val vibeColor = MaterialTheme.colorScheme.secondary

    val minScale = if (state.durationMs > 0 && canvasSize.width > 0) {
        canvasSize.width.toFloat() / state.durationMs
    } else {
        0.004f
    }
    val zoomBy: (Float) -> Unit = { factor ->
        val oldScale = viewport.pxPerMs.takeIf { it > 0f } ?: minScale
        val newScale = (oldScale * factor).coerceIn(minScale, maxOf(minScale, MAX_PX_PER_MS))
        if (canvasSize.width > 0 && newScale > 0f) {
            val centerMs = viewport.startMs + (canvasSize.width / 2f / oldScale).toLong()
            viewport.pxPerMs = newScale
            val visibleMs = (canvasSize.width / newScale).toLong()
            viewport.startMs = (centerMs - canvasSize.width / 2f / newScale).toLong()
                .coerceIn(0, (state.durationMs - visibleMs).coerceAtLeast(0))
        }
    }

    val clipsState by rememberUpdatedState(renderClips)
    val selectedState by rememberUpdatedState(selectedId)
    val durationState by rememberUpdatedState(state.durationMs)
    val updateClipState by rememberUpdatedState(onUpdateClip)
    val seekState by rememberUpdatedState(onSeek)
    val canvasSizeState by rememberUpdatedState(canvasSize)
    val gridState by rememberUpdatedState(grid)
    val snapState by rememberUpdatedState(snapOn)
    val positionState by rememberUpdatedState(state.positionMs)
    val loopStartState by rememberUpdatedState(loopStartMs)
    val loopEndState by rememberUpdatedState(loopEndMs)
    val loopingState by rememberUpdatedState(looping)
    val vibeState by rememberUpdatedState(vibe)
    val setLoopRangeState by rememberUpdatedState(onSetLoopRange)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
    ) {
        if (!landscape) {
            Spacer(Modifier.height(8.dp))
            Text(
                state.title.ifBlank { "Audio track" },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Tap a clip to edit · drag to move · drag an edge to trim",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton(
                onClick = { if (state.isPlaying) onPause() else onTogglePlayback() },
                modifier = Modifier.size(52.dp),
            ) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Stop" else "Play",
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                formatPrecise(state.positionMs),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "/ ${formatPrecise(state.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { zoomBy(1f / 1.6f) }) {
                Icon(Icons.Filled.Remove, contentDescription = "Zoom out")
            }
            IconButton(onClick = { zoomBy(1.6f) }) {
                Icon(Icons.Filled.Add, contentDescription = "Zoom in")
            }
            IconToggleButton(
                checked = snapOn,
                onCheckedChange = { snapOn = it },
            ) {
                Icon(
                    Icons.Filled.PushPin,
                    contentDescription = if (snapOn) "Snap to 1/16 on" else "Snap to 1/16 off",
                    tint = if (snapOn) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(TIMELINE_H)
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val scale = viewport.pxPerMs
                        val sizeNow = canvasSizeState
                        val durationNow = durationState
                        if (scale <= 0f || sizeNow.width == 0 || durationNow <= 0) {
                            return@awaitEachGesture
                        }

                        val laneH = LANE_H.toPx()
                        val kickTop = KICK_TOP.toPx()
                        val bassTop = BASS_TOP.toPx()
                        val waveBottom = WAVE_TOP.toPx() + WAVE_H.toPx()
                        val handleW = 14.dp.toPx()
                        val minClipMs = 150L
                        val viewStart = viewport.startMs

                        fun clipLeft(clip: HapticClip) = (clip.startMs - viewStart) * scale
                        fun clipWidth(clip: HapticClip) = clip.durationMs * scale

                        val gridNow = gridState
                        val snapNow = snapState
                        fun snapped(ms: Long): Long =
                            if (snapNow && gridNow != null) gridNow.snap(ms) else ms

                        var hit: HapticClip? = null
                        var mode = DragMode.Pan

                        // FL-style loop band: grab either side to resize.
                        val loopStartNow = loopStartState ?: 0L
                        val loopEndNow = loopEndState ?: minOf(LOOP_DEFAULT_MS, durationNow)
                        val loopStartX = (loopStartNow - viewStart) * scale
                        val loopEndX = (loopEndNow - viewStart) * scale
                        val loopHandle = 16.dp.toPx()
                        val loopHitTop = WAVE_TOP.toPx() - 4.dp.toPx()
                        val loopHitBottom = WAVE_TOP.toPx() + 18.dp.toPx()
                        if (down.position.y in loopHitTop..loopHitBottom) {
                            if (abs(down.position.x - loopStartX) <= loopHandle) {
                                mode = DragMode.LoopStart
                            } else if (abs(down.position.x - loopEndX) <= loopHandle) {
                                mode = DragMode.LoopEnd
                            }
                        }

                        val selectedNow = clipsState.firstOrNull { it.id == selectedState }
                        if (mode == DragMode.Pan && selectedNow != null) {
                            val top = if (selectedNow.lane == HapticLane.KICK) kickTop else bassTop
                            val left = clipLeft(selectedNow)
                            val right = left + clipWidth(selectedNow)
                            if (down.position.y in top..(top + laneH) &&
                                down.position.x in (left - handleW)..(right + handleW)
                            ) {
                                hit = selectedNow
                                mode = when {
                                    abs(down.position.x - left) <= handleW -> DragMode.TrimStart
                                    abs(down.position.x - right) <= handleW -> DragMode.TrimEnd
                                    else -> DragMode.Move
                                }
                            }
                        }
                        if (hit == null && mode == DragMode.Pan) {
                            for (clip in clipsState.asReversed()) {
                                val top = if (clip.lane == HapticLane.KICK) kickTop else bassTop
                                val left = clipLeft(clip)
                                val right = left + clipWidth(clip)
                                if (down.position.y in top..(top + laneH) &&
                                    down.position.x in left..right
                                ) {
                                    hit = clip
                                    mode = DragMode.Move
                                    break
                                }
                            }
                        }
                        // The playhead knob is the only scrub handle; everything else pans.
                        val knobX = (positionState - viewStart) * scale
                        val knobHit = down.position.y <= WAVE_TOP.toPx() &&
                            abs(down.position.x - knobX) <= 22.dp.toPx()
                        if (hit == null && mode == DragMode.Pan && knobHit) {
                            mode = DragMode.Scrub
                        }

                        val original = hit
                        var preview: HapticClip? = null
                        var moved = false
                        var pinching = false
                        var pinchSpan = 0f
                        var pinchStartScale = 0f
                        var pinchAnchorMs = 0L
                        val panStart = viewport.startMs

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                // Two fingers only zoom the view; clips, selection,
                                // playhead and drag preview are left untouched.
                                val a = pressed[0].position
                                val b = pressed[1].position
                                val span = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1f)
                                val centroidX = (a.x + b.x) / 2f
                                if (!pinching) {
                                    pinching = true
                                    moved = true
                                    preview = null
                                    dragPreview = null
                                    pinchSpan = span
                                    pinchStartScale = viewport.pxPerMs.takeIf { it > 0f } ?: scale
                                    pinchAnchorMs = viewport.startMs +
                                        (centroidX / pinchStartScale).roundToLong()
                                }
                                val fit = sizeNow.width.toFloat() / durationNow
                                val newScale = (pinchStartScale * (span / pinchSpan))
                                    .coerceIn(fit, maxOf(fit, MAX_PX_PER_MS))
                                viewport.pxPerMs = newScale
                                val visibleMs = (sizeNow.width / newScale).toLong()
                                viewport.startMs =
                                    (pinchAnchorMs - (centroidX / newScale).roundToLong())
                                        .coerceIn(0, (durationNow - visibleMs).coerceAtLeast(0))
                                userPanned = true
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (pinching) break
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break

                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!moved && (abs(dx) > viewConfiguration.touchSlop ||
                                    abs(dy) > viewConfiguration.touchSlop)
                            ) {
                                moved = true
                            }
                            if (!moved) continue

                            when {
                                mode == DragMode.Move && original != null -> {
                                    val deltaMs = (dx / scale).roundToLong()
                                    val start = snapped(original.startMs + deltaMs).coerceIn(
                                        0,
                                        (durationNow - original.durationMs).coerceAtLeast(0),
                                    )
                                    preview = original.copy(startMs = start)
                                }

                                mode == DragMode.TrimStart && original != null -> {
                                    val end = original.startMs + original.durationMs
                                    val start = snapped(original.startMs + (dx / scale).roundToLong())
                                        .coerceIn(0, (end - minClipMs).coerceAtLeast(0))
                                    preview = original.copy(
                                        startMs = start,
                                        durationMs = end - start,
                                    )
                                }

                                mode == DragMode.TrimEnd && original != null -> {
                                    val edge = snapped(
                                        original.startMs + original.durationMs + (dx / scale).roundToLong(),
                                    )
                                    val length = (edge - original.startMs).coerceIn(
                                        minClipMs,
                                        (durationNow - original.startMs).coerceAtLeast(minClipMs),
                                    )
                                    preview = original.copy(durationMs = length)
                                }

                                mode == DragMode.LoopStart -> {
                                    val at = snapped(
                                        viewStart + (change.position.x / scale).roundToLong(),
                                    ).coerceIn(0, (loopEndNow - LOOP_MIN_GAP_MS).coerceAtLeast(0))
                                    setLoopRangeState(at, loopEndNow)
                                }

                                mode == DragMode.LoopEnd -> {
                                    val at = snapped(
                                        viewStart + (change.position.x / scale).roundToLong(),
                                    ).coerceIn(
                                        (loopStartNow + LOOP_MIN_GAP_MS).coerceAtMost(durationNow),
                                        durationNow,
                                    )
                                    setLoopRangeState(loopStartNow, at)
                                }

                                mode == DragMode.Scrub -> {
                                    scrubMs = (viewStart + (change.position.x / scale).roundToLong())
                                        .coerceIn(0, durationNow)
                                }

                                mode == DragMode.Pan -> {
                                    userPanned = true
                                    val visibleMs = (sizeNow.width / scale).toLong()
                                    viewport.startMs =
                                        (panStart - (dx / scale).roundToLong()).coerceIn(
                                            0,
                                            (durationNow - visibleMs).coerceAtLeast(0),
                                        )
                                }
                            }
                            if (preview != null) dragPreview = preview
                            change.consume()
                        }

                        if (!pinching) {
                            if (!moved) {
                                if (hit != null) {
                                    selectedId = hit.id
                                } else if (down.position.y <= waveBottom) {
                                    val atMs = viewStart + (down.position.x / scale).roundToLong()
                                    seekState(atMs.coerceIn(0, durationNow))
                                } else {
                                    selectedId = null
                                }
                            } else if (mode == DragMode.Scrub) {
                                scrubMs?.let(seekState)
                            } else {
                                preview?.let(updateClipState)
                            }
                        }
                        scrubMs = null
                        dragPreview = null
                    }
                },
        ) {
            val scale = viewport.pxPerMs.takeIf { it > 0f } ?: minScale
            if (scale <= 0f) return@Canvas
            val start = viewport.startMs
            val width = size.width
            val height = size.height
            val rulerH = RULER_H.toPx()
            val waveTop = WAVE_TOP.toPx()
            val waveH = WAVE_H.toPx()
            val vibeTop = VIBE_TOP.toPx()
            val vibeH = VIBE_H.toPx()
            val laneH = LANE_H.toPx()
            val kickTop = KICK_TOP.toPx()
            val bassTop = BASS_TOP.toPx()
            val corner = 8.dp.toPx()

            // Ruler.
            val tickMs = chooseTickMs(scale, 72.dp.toPx())
            var tick = ceil(start.toDouble() / tickMs).toLong() * tickMs
            while (tick <= start + width / scale) {
                val x = (tick - start) * scale
                drawLine(
                    color = textColor.copy(alpha = 0.45f),
                    start = Offset(x, rulerH - 6.dp.toPx()),
                    end = Offset(x, rulerH),
                    strokeWidth = 1.dp.toPx(),
                )
                drawContext.canvas.nativeCanvas.drawText(
                    formatTimeline(tick),
                    x + 3.dp.toPx(),
                    rulerH - 8.dp.toPx(),
                    labelPaint,
                )
                tick += tickMs
            }

            // Waveform strip.
            drawRoundRect(
                color = laneColor.copy(alpha = 0.22f),
                topLeft = Offset(0f, waveTop),
                size = Size(width, waveH),
                cornerRadius = CornerRadius(corner),
            )
            val centerY = waveTop + waveH / 2f
            drawLine(
                color = textColor.copy(alpha = 0.20f),
                start = Offset(0f, centerY),
                end = Offset(width, centerY),
                strokeWidth = 1.dp.toPx(),
            )
            if (waveform.isNotEmpty() && durationState > 0) {
                val step = 2.dp.toPx()
                var x = 0f
                while (x <= width) {
                    val at = start + (x / scale).roundToLong()
                    val bin = ((at.toFloat() / durationState) * waveform.size)
                        .toInt()
                        .coerceIn(0, waveform.lastIndex)
                    val endAt = start + ((x + step) / scale).roundToLong()
                    val endBin = ((endAt.toFloat() / durationState) * waveform.size)
                        .toInt()
                        .coerceIn(bin, waveform.lastIndex)
                    var peak = 0
                    for (b in bin..endBin) {
                        val value = waveform[b].toInt() and 0xFF
                        if (value > peak) peak = value
                    }
                    val half = (peak / 255f) * (waveH / 2f) * 0.92f
                    if (half > 0f) {
                        drawLine(
                            color = waveColor,
                            start = Offset(x, centerY - half),
                            end = Offset(x, centerY + half),
                            strokeWidth = 1.6.dp.toPx(),
                        )
                    }
                    x += step
                }
            }

            // Composed vibration intensity: what the motor will actually play.
            drawRoundRect(
                color = laneColor.copy(alpha = 0.30f),
                topLeft = Offset(0f, vibeTop),
                size = Size(width, vibeH),
                cornerRadius = CornerRadius(corner),
            )
            val envelope = vibeState
            if (envelope != null && envelope.amplitudes.isNotEmpty() && durationState > 0) {
                val frameMs = envelope.frameMs.coerceAtLeast(1)
                val step = 2.dp.toPx()
                var x = 0f
                while (x <= width) {
                    val at = start + (x / scale).roundToLong()
                    val bin = (at / frameMs)
                        .toInt()
                        .coerceIn(0, envelope.amplitudes.lastIndex)
                    val endAt = start + ((x + step) / scale).roundToLong()
                    val endBin = (endAt / frameMs)
                        .toInt()
                        .coerceIn(bin, envelope.amplitudes.lastIndex)
                    var peak = 0
                    for (b in bin..endBin) {
                        val value = envelope.amplitudes[b].toInt() and 0xFF
                        if (value > peak) peak = value
                    }
                    val h = (peak / 255f) * vibeH * 0.92f
                    if (h > 0f) {
                        drawRect(
                            color = vibeColor.copy(alpha = 0.85f),
                            topLeft = Offset(x, vibeTop + vibeH - h),
                            size = Size(step * 0.72f, h),
                        )
                    }
                    x += step
                }
            }

            // Lane backgrounds.
            for (top in listOf(kickTop, bassTop)) {
                drawRoundRect(
                    color = laneColor,
                    topLeft = Offset(0f, top),
                    size = Size(width, laneH),
                    cornerRadius = CornerRadius(corner),
                )
            }

            // Loop selection tint behind the clips (yellow band on top below).
            val loopA = loopStartState ?: 0L
            val loopB = loopEndState ?: minOf(LOOP_DEFAULT_MS, durationState)
            val loopLeft = ((loopA - start) * scale).coerceIn(0f, width)
            val loopRight = ((loopB - start) * scale).coerceIn(0f, width)
            if (loopRight > loopLeft) {
                drawRect(
                    color = loopColor.copy(
                        alpha = if (loopingState) 0.16f else 0.08f,
                    ),
                    topLeft = Offset(loopLeft, 0f),
                    size = Size(loopRight - loopLeft, height),
                )
            }

            // Analysed content behind the manual clips: a tick per detected
            // kick and the gated bass level as a line. Hidden when the matching
            // auto switch is off, because it will not play either.
            val lanes = autoLanes
            if (lanes != null && durationState > 0 && lanes.bass.isNotEmpty()) {
                val frameMs = lanes.frameMs.coerceAtLeast(1)
                if (autoKick) {
                    val tickW = 2.dp.toPx()
                    for (frame in lanes.kickOnsets) {
                        val x = (frame.toLong() * frameMs - start) * scale
                        if (x < -tickW || x > width) continue
                        drawRoundRect(
                            color = kickColor.copy(alpha = 0.30f),
                            topLeft = Offset(x, kickTop + 5.dp.toPx()),
                            size = Size(tickW, laneH - 10.dp.toPx()),
                            cornerRadius = CornerRadius(1.dp.toPx()),
                        )
                    }
                }
                if (autoBass) {
                    val step = 2.dp.toPx()
                    val bottom = bassTop + laneH - 3.dp.toPx()
                    var x = 0f
                    var previous: Offset? = null
                    while (x <= width) {
                        val at = start + (x / scale).roundToLong()
                        val frame = (at / frameMs)
                            .toInt()
                            .coerceIn(0, lanes.bass.lastIndex)
                        val level = (lanes.bass[frame].toInt() and 0xFF) / 255f
                        val point = Offset(x, bottom - level * laneH * 0.55f)
                        if (previous != null) {
                            drawLine(
                                color = bassColor.copy(alpha = 0.55f),
                                start = previous!!,
                                end = point,
                                strokeWidth = 1.4.dp.toPx(),
                            )
                        }
                        previous = point
                        x += step
                    }
                }
            }

            // Clips.
            for (clip in clipsState) {
                val left = (clip.startMs - start) * scale
                val clipWidth = clip.durationMs * scale
                if (left > width || left + clipWidth < 0f) continue
                val top = if (clip.lane == HapticLane.KICK) kickTop else bassTop
                val color = if (clip.lane == HapticLane.KICK) kickColor else bassColor
                val bottom = top + laneH

                if (clip.lane == HapticLane.KICK) {
                    drawRoundRect(
                        color = color.copy(alpha = 0.25f + 0.55f * clip.intensity.coerceIn(0f, 1f)),
                        topLeft = Offset(left, top),
                        size = Size(clipWidth.coerceAtLeast(2.dp.toPx()), laneH),
                        cornerRadius = CornerRadius(corner),
                    )
                } else {
                    // Gradient fill shows where the smooth fade in/out lands.
                    val alpha = 0.25f + 0.55f * clip.intensity.coerceIn(0f, 1f)
                    val widthPx = clipWidth.coerceAtLeast(1f)
                    val fadeInStop = (clip.fadeInMs * scale / widthPx).coerceIn(0f, 0.49f)
                    val fadeOutStop = 1f - (clip.fadeOutMs * scale / widthPx).coerceIn(0f, 0.49f)
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            0f to color.copy(alpha = alpha * 0.12f),
                            fadeInStop to color.copy(alpha = alpha),
                            fadeOutStop to color.copy(alpha = alpha),
                            1f to color.copy(alpha = alpha * 0.12f),
                        ),
                        topLeft = Offset(left, top),
                        size = Size(clipWidth.coerceAtLeast(2.dp.toPx()), laneH),
                        cornerRadius = CornerRadius(corner),
                    )
                }

                if (clip.lane == HapticLane.KICK) {
                    val gridDraw = grid
                    val hits = if (gridDraw == null || clip.division == 0) {
                        listOf(clip.startMs)
                    } else if (gridDraw.stepMs(clip.division) * scale < 4.dp.toPx()) {
                        emptyList()
                    } else {
                        gridDraw.hits(clip.startMs, clip.startMs + clip.durationMs, clip.division)
                    }
                    for (at in hits) {
                        val x = (at - start) * scale
                        if (x in 0f..width) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.55f),
                                start = Offset(x, top + 5.dp.toPx()),
                                end = Offset(x, bottom - 5.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                    }
                }

                if (clip.id == selectedId) {
                    drawRoundRect(
                        color = selectedColor,
                        topLeft = Offset(left, top),
                        size = Size(clipWidth.coerceAtLeast(2.dp.toPx()), laneH),
                        cornerRadius = CornerRadius(corner),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    val handleW = 4.dp.toPx()
                    for (hx in listOf(left, left + clipWidth - handleW)) {
                        drawRoundRect(
                            color = selectedColor,
                            topLeft = Offset(hx, top + 3.dp.toPx()),
                            size = Size(handleW, laneH - 6.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                    }
                }
            }

            // Fixed lane labels.
            drawContext.canvas.nativeCanvas.drawText(
                "VIBE",
                8.dp.toPx(),
                vibeTop + 12.dp.toPx(),
                laneLabelPaint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                "KICK",
                8.dp.toPx(),
                kickTop + 14.dp.toPx(),
                laneLabelPaint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                "BASS",
                8.dp.toPx(),
                bassTop + 14.dp.toPx(),
                laneLabelPaint,
            )

            // Yellow loop bar with side handles. The full band is draggable at
            // its edges, so the selection is visible even when loop is off.
            if (loopRight > loopLeft) {
                val barH = 9.dp.toPx()
                drawRoundRect(
                    color = loopColor.copy(alpha = if (loopingState) 0.92f else 0.42f),
                    topLeft = Offset(loopLeft, waveTop),
                    size = Size(loopRight - loopLeft, barH),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
                val handleW = 5.dp.toPx()
                val handleH = 18.dp.toPx()
                for (hx in listOf(loopLeft, loopRight)) {
                    if (hx < -handleW || hx > width + handleW) continue
                    drawRoundRect(
                        color = loopColor,
                        topLeft = Offset(hx - handleW / 2f, waveTop - 3.dp.toPx()),
                        size = Size(handleW, handleH),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                }
            }

            // Playhead.
            val playheadX = ((scrubMs ?: state.positionMs) - start) * scale
            if (playheadX in 0f..width) {
                drawLine(
                    color = playheadColor,
                    start = Offset(playheadX, 0f),
                    end = Offset(playheadX, height),
                    strokeWidth = 2.dp.toPx(),
                )
                drawCircle(
                    color = playheadColor,
                    radius = 4.dp.toPx(),
                    center = Offset(playheadX, 2.dp.toPx()),
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val shownBpm = grid?.bpm
            IconButton(
                onClick = { onSetBpm(BeatGrid.clampBpm((shownBpm ?: 120f) - 1f)) },
                enabled = shownBpm != null,
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "Lower BPM")
            }
            Text(
                "BPM ${shownBpm?.roundToInt() ?: "–"}",
                style = MaterialTheme.typography.titleSmall,
            )
            IconButton(
                onClick = { onSetBpm(BeatGrid.clampBpm((shownBpm ?: 120f) + 1f)) },
                enabled = shownBpm != null,
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Raise BPM")
            }
            TextButton(onClick = { onSetBpm(null) }, enabled = bpmOverride != null) {
                Text(if (bpmOverride == null) "Auto" else "Use auto")
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onSetSpeed(nextSpeed(state.speed)) }) {
                Text(speedLabel(state.speed))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val loopReady = state.durationMs >= LOOP_MIN_GAP_MS
            val shownStart = loopStartMs ?: 0L
            val shownEnd = loopEndMs ?: minOf(LOOP_DEFAULT_MS, state.durationMs)
            FilterChip(
                selected = looping,
                onClick = { onSetLooping(!looping) },
                enabled = loopReady,
                label = { Text("Loop") },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Repeat,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
            Text(
                "${formatPrecise(shownStart)} – ${formatPrecise(shownEnd)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSetLoopStart, enabled = loopReady) { Text("Set A") }
            TextButton(onClick = onSetLoopEnd, enabled = loopReady) { Text("Set B") }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = autoKick,
                onClick = { onSetAutoKick(!autoKick) },
                label = { Text("Auto kick") },
            )
            FilterChip(
                selected = autoBass,
                onClick = { onSetAutoBass(!autoBass) },
                label = { Text("Auto bass") },
            )
            if (autoKick && autoLanes?.kickOnsets?.isNotEmpty() == true) {
                TextButton(onClick = { showEditAuto = true }) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit")
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val canAdd = state.durationMs > 0 && entry?.status == AnalysisStatus.Ready
            Button(
                onClick = { onAddClip(HapticLane.KICK, snapOn, 0) },
                enabled = canAdd,
                modifier = Modifier.weight(1f),
            ) {
                Text("Kick")
            }
            FilledTonalButton(
                onClick = { onAddClip(HapticLane.BASS, snapOn, 0) },
                enabled = canAdd,
                modifier = Modifier.weight(1f),
            ) {
                Text("Bass")
            }
            FilledTonalButton(
                onClick = { onAddClip(HapticLane.KICK, snapOn, 16) },
                enabled = canAdd,
                modifier = Modifier.weight(1f),
            ) {
                Text("Spam")
            }
            if (clips.isNotEmpty()) {
                TextButton(onClick = { showReset = true }) { Text("Reset") }
            }
        }
        if (!landscape) {
            Text(
                "Kick hit lands at the playhead and snaps to the grid while Snap is on. " +
                    "Faint ticks and the thin line are the auto-detected kicks and " +
                    "bass; solid bars are your clips. Spam adds a bar of 1/16 kicks; " +
                    "select it to change Repeat or drag it longer. VIBE is the motor's " +
                    "combined waveform (kick + bass). Bass fades ease in and out; drag " +
                    "the yellow loop edges to resize.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (selected != null) {
            Spacer(Modifier.height(8.dp))
            ClipOptions(
                clip = selected,
                onUpdate = onUpdateClip,
                onDelete = {
                    onRemoveClip(selected.id)
                    selectedId = null
                },
                onClose = { selectedId = null },
                modifier = Modifier.weight(1f),
            )
        } else {
            if (!landscape) {
                Text(
                    "No clip selected. Kick clips hit once or on the BPM grid; bass clips sustain with fades.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Spacer(Modifier.weight(1f))
        }
    }

    if (showEditAuto) {
        AlertDialog(
            onDismissRequest = { showEditAuto = false },
            title = { Text("Edit auto kicks?") },
            text = {
                Text(
                    "Every auto-detected kick becomes a normal clip and Auto kick turns " +
                        "off, so you can move or delete each one. Reset restores the " +
                        "automatic map.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEditAuto = false
                        onMakeAutoKicksEditable()
                    },
                ) { Text("Make editable") }
            },
            dismissButton = {
                TextButton(onClick = { showEditAuto = false }) { Text("Cancel") }
            },
        )
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("Reset to auto?") },
            text = {
                Text("This deletes every manual clip for this track and restores the analyzed haptics.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearProject()
                        selectedId = null
                        showReset = false
                    },
                ) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ClipOptions(
    clip: HapticClip,
    onUpdate: (HapticClip) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (clip.lane == HapticLane.KICK) "Kick clip" else "Bass clip",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${formatPrecise(clip.startMs)} · ${formatSeconds(clip.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close options")
                }
            }

            Text(
                "Intensity ${(clip.intensity * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = clip.intensity,
                onValueChange = { onUpdate(clip.copy(intensity = it)) },
                valueRange = 0f..1f,
            )

            if (clip.lane == HapticLane.KICK) {
                Text("Repeat", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "One hit", 4 to "1/4", 8 to "1/8", 16 to "1/16").forEach { (division, label) ->
                        FilterChip(
                            selected = clip.division == division,
                            onClick = { onUpdate(clip.copy(division = division)) },
                            label = { Text(label) },
                        )
                    }
                }
                Text(
                    if (clip.division == 0) {
                        "One kick at the clip start."
                    } else {
                        "Kicks land on the track grid, following the BPM above."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Fade in ${clip.fadeInMs} ms",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = clip.fadeInMs.toFloat(),
                    onValueChange = { onUpdate(clip.copy(fadeInMs = it.roundToLong())) },
                    valueRange = 0f..1_000f,
                    steps = 19,
                )
                Text(
                    "Fade out ${clip.fadeOutMs} ms",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = clip.fadeOutMs.toFloat(),
                    onValueChange = { onUpdate(clip.copy(fadeOutMs = it.roundToLong())) },
                    valueRange = 0f..2_000f,
                    steps = 19,
                )
            }

            OutlinedButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Delete clip")
            }
        }
    }
}

private fun chooseTickMs(pxPerMs: Float, minSpacingPx: Float): Long {
    val candidates = longArrayOf(
        1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L,
    )
    return candidates.firstOrNull { it * pxPerMs >= minSpacingPx } ?: candidates.last()
}

private fun formatTimeline(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0) / 1000).toInt()
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatPrecise(ms: Long): String {
    val value = ms.coerceAtLeast(0)
    val tenths = (value % 1000) / 100
    return "%d:%02d.%d".format(value / 60_000, (value / 1000) % 60, tenths)
}

private fun formatSeconds(ms: Long): String =
    if (ms < 1000) "${ms} ms" else String.format("%.1f s", ms / 1000f)

private fun speedLabel(speed: Float): String = when {
    speed >= 0.99f -> "1×"
    speed >= 0.49f -> "0.5×"
    else -> "0.25×"
}

private fun nextSpeed(current: Float): Float = when {
    current > 0.75f -> 0.5f
    current > 0.3f -> 0.25f
    else -> 1f
}
