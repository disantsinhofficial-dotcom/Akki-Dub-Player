package com.akki.dubplayer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.layout.*
import android.app.Activity
import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.TrackSelectionDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun VideoPlayer(
    videoUri: android.net.Uri,
    subtitleUri: android.net.Uri? = null,
    externalAudioUri: android.net.Uri? = null,
    onChooseSubtitle: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("playback_positions", 0) }
    val player = remember(context) { ExoPlayer.Builder(context).build() }
    val dubbingPlayer = remember(context) { ExoPlayer.Builder(context).build() }
    var dubbingDelayMs by remember(videoUri, externalAudioUri) { mutableIntStateOf(preferences.getInt("dubbing_delay_${videoUri}_${externalAudioUri}", 0).coerceIn(-5000, 5000)) }
    var speedIndex by remember { mutableIntStateOf(2) }
    var subtitleDelayMs by remember(videoUri, subtitleUri) { mutableIntStateOf(preferences.getInt("subtitle_delay_${videoUri}_${subtitleUri}", 0)) }
    var subtitleStatus by remember { mutableStateOf<String?>(null) }
    val exportScope = rememberCoroutineScope()
    val writeAdjustedSubtitle: (android.net.Uri?) -> Unit = { destination ->
        if (destination != null) {
            val source = subtitleUri
            if (source == null) {
                subtitleStatus = "Load an SRT/VTT subtitle before exporting."
            } else {
                exportScope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            val original = context.contentResolver.openInputStream(source)
                                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                ?: error("Unable to read subtitle file")
                            val adjusted = SubtitleTiming.shiftText(original, subtitleDelayMs)
                            context.contentResolver.openOutputStream(destination, "wt")
                                ?.bufferedWriter(Charsets.UTF_8)?.use { it.write(adjusted) }
                                ?: error("Unable to create the exported subtitle file")
                        }
                    }
                    subtitleStatus = result.fold(
                        { "Adjusted subtitle saved successfully." },
                        { "Subtitle export failed: ${it.message ?: "file error"}" }
                    )
                }
            }
        }
    }
    val exportSrtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-subrip"),
        writeAdjustedSubtitle
    )
    val exportVttLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/vtt"),
        writeAdjustedSubtitle
    )
    val subtitleSizes = listOf(0.85f, 1f, 1.2f, 1.4f)
    var subtitleSizeIndex by remember(videoUri, subtitleUri) { mutableIntStateOf(preferences.getInt("subtitle_size_${videoUri}_${subtitleUri}", 1).coerceIn(0, 3)) }
    var subtitleStyleIndex by remember(videoUri, subtitleUri) { mutableIntStateOf(preferences.getInt("subtitle_style_${videoUri}_${subtitleUri}", 0).coerceIn(0, 2)) }
    val subtitleStyles = listOf("Classic", "Yellow", "High contrast")
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    val positionKey = remember(videoUri) { videoUri.toString() }

    LaunchedEffect(videoUri, subtitleUri, subtitleDelayMs) {
        preferences.edit().putInt("subtitle_delay_${videoUri}_${subtitleUri}", subtitleDelayMs).apply()
    }

    LaunchedEffect(videoUri, externalAudioUri, dubbingDelayMs) {
        preferences.edit().putInt("dubbing_delay_${videoUri}_${externalAudioUri}", dubbingDelayMs).apply()
    }

    LaunchedEffect(videoUri, subtitleUri, subtitleSizeIndex) {
        preferences.edit().putInt("subtitle_size_${videoUri}_${subtitleUri}", subtitleSizeIndex).apply()
    }

    LaunchedEffect(videoUri, subtitleUri, subtitleStyleIndex) {
        preferences.edit().putInt("subtitle_style_${videoUri}_${subtitleUri}", subtitleStyleIndex).apply()
    }

    LaunchedEffect(player, videoUri, subtitleUri, externalAudioUri, subtitleDelayMs) {
        val playbackSubtitle = if (subtitleUri != null && subtitleDelayMs != 0) {
            runCatching { createShiftedSubtitle(context, subtitleUri, subtitleDelayMs) }
                .onFailure { subtitleStatus = "Could not apply subtitle delay: ${it.message ?: "file error"}" }
                .getOrNull()
                ?.let { android.net.Uri.fromFile(it) }
                ?: subtitleUri
        } else subtitleUri

        if (subtitleUri == null) subtitleStatus = null
        else if (subtitleDelayMs == 0) subtitleStatus = "External subtitle delay: 0 ms"
        else if (playbackSubtitle != subtitleUri) subtitleStatus = "External subtitle delay: ${subtitleDelayMs} ms"

        val itemBuilder = MediaItem.Builder().setUri(videoUri)
        if (playbackSubtitle != null) {
            val name = playbackSubtitle.lastPathSegment.orEmpty().lowercase(Locale.ROOT)
            val mime = if (name.endsWith(".vtt")) "text/vtt" else "application/x-subrip"
            itemBuilder.setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(playbackSubtitle)
                    .setMimeType(mime)
                    .setLanguage("und")
                    .setLabel("External subtitles")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            ))
        }
        val savedPosition = preferences.getLong(positionKey, 0L)
        val videoSource = DefaultMediaSourceFactory(context).createMediaSource(itemBuilder.build())
        player.volume = if (externalAudioUri != null) 0f else 1f
        player.setMediaSource(videoSource)
        player.prepare()
        if (savedPosition > 0L) player.seekTo(savedPosition)
        player.playWhenReady = true
    }

    LaunchedEffect(dubbingPlayer, externalAudioUri) {
        if (externalAudioUri == null) {
            dubbingPlayer.stop()
            dubbingPlayer.clearMediaItems()
        } else {
            dubbingPlayer.setMediaItem(MediaItem.fromUri(externalAudioUri))
            dubbingPlayer.prepare()
            dubbingPlayer.playWhenReady = false
        }
    }

    LaunchedEffect(player, dubbingPlayer, externalAudioUri, dubbingDelayMs, speedIndex) {
        while (true) {
            if (externalAudioUri != null && player.playbackState == androidx.media3.common.Player.STATE_READY) {
                val videoPosition = player.currentPosition.coerceAtLeast(0L)
                val waitForDelay = AudioSyncMath.shouldWaitForDelayedAudio(videoPosition, dubbingDelayMs)
                if (waitForDelay || !player.isPlaying) {
                    dubbingPlayer.playWhenReady = false
                } else {
                    val target = AudioSyncMath.targetAudioPositionMs(videoPosition, dubbingDelayMs)
                    val audioDuration = dubbingPlayer.duration
                    if (AudioSyncMath.isPastAudioEnd(target, audioDuration)) {
                        dubbingPlayer.playWhenReady = false
                    } else {
                        if (dubbingPlayer.playbackState == androidx.media3.common.Player.STATE_READY &&
                            AudioSyncMath.needsCorrection(videoPosition, dubbingPlayer.currentPosition, dubbingDelayMs)) {
                            dubbingPlayer.seekTo(target)
                        }
                        dubbingPlayer.setPlaybackSpeed(speeds[speedIndex])
                        dubbingPlayer.playWhenReady = true
                    }
                }
            } else {
                dubbingPlayer.playWhenReady = false
            }
            delay(100)
        }
    }

    LaunchedEffect(player, positionKey) {
        while (true) {
            if (player.isPlaying && player.currentPosition > 0L) {
                preferences.edit().putLong(positionKey, player.currentPosition).apply()
            }
            delay(2000)
        }
    }

    DisposableEffect(player, dubbingPlayer, positionKey) {
        onDispose {
            if (player.currentPosition > 0L) {
                preferences.edit().putLong(positionKey, player.currentPosition).apply()
            }
            player.release()
            dubbingPlayer.release()
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            factory = { viewContext -> PlayerView(viewContext).apply {
                this.player = player
                useController = true
                controllerAutoShow = true
            } },
            update = { view ->
                view.player = player
                view.subtitleView?.apply {
                    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleSizes[subtitleSizeIndex])
                    setStyle(subtitleCaptionStyle(subtitleStyleIndex))
                }
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    (context as? Activity)?.enterPictureInPictureMode(
                        PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                    )
                }
            }, modifier = Modifier.weight(1f), enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) { Text("PiP") }
            OutlinedButton(onClick = {
                TrackSelectionDialogBuilder(context, "Audio tracks", player, C.TRACK_TYPE_AUDIO).build().show()
            }, modifier = Modifier.weight(1f)) { Text("Audio") }
            OutlinedButton(onClick = {
                TrackSelectionDialogBuilder(context, "Subtitles", player, C.TRACK_TYPE_TEXT).build().show()
            }, modifier = Modifier.weight(1f)) { Text("Tracks") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onChooseSubtitle, modifier = Modifier.weight(1f)) {
                Text(if (subtitleUri == null) "Load SRT/VTT" else "Change subtitles")
            }
            OutlinedButton(onClick = {
                speedIndex = (speedIndex + 1) % speeds.size
                player.setPlaybackSpeed(speeds[speedIndex])
            }, modifier = Modifier.weight(1f)) { Text("Speed: ${speeds[speedIndex]}x") }
        }
        if (externalAudioUri != null) {
            Text("Hindi dubbing sync: ${if (dubbingDelayMs > 0) "+" else ""}${dubbingDelayMs} ms")
            Slider(
                value = dubbingDelayMs.toFloat(),
                onValueChange = { dubbingDelayMs = (kotlin.math.round(it / 100f) * 100f).toInt().coerceIn(-5000, 5000) },
                valueRange = -5000f..5000f,
                steps = 99
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(onClick = { dubbingDelayMs = (dubbingDelayMs - 100).coerceAtLeast(-5000) }) { Text("−100 ms") }
                OutlinedButton(onClick = { dubbingDelayMs = 0 }) { Text("Reset sync") }
                OutlinedButton(onClick = { dubbingDelayMs = (dubbingDelayMs + 100).coerceAtMost(5000) }) { Text("+100 ms") }
            }
            Text("Original video audio is muted while the external Hindi track is active.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        }
        if (subtitleUri != null) {
            Text("Subtitle delay (external SRT/VTT): ${subtitleDelayMs} ms")
            Slider(
                value = subtitleDelayMs.toFloat(),
                onValueChange = { subtitleDelayMs = (it / 250f).toInt() * 250 },
                valueRange = -5000f..5000f,
                steps = 39
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(onClick = { subtitleDelayMs = (subtitleDelayMs - 250).coerceAtLeast(-5000) }) { Text("−250 ms") }
                OutlinedButton(onClick = { subtitleDelayMs = 0 }) { Text("Reset") }
                OutlinedButton(onClick = { subtitleDelayMs = (subtitleDelayMs + 250).coerceAtMost(5000) }) { Text("+250 ms") }
            }
            OutlinedButton(
                onClick = {
                    val sourceName = subtitleUri.lastPathSegment.orEmpty()
                    val baseName = sourceName.substringAfterLast('/').substringBeforeLast('.', "subtitles")
                        .ifBlank { "subtitles" } + "_adjusted"
                    if (sourceName.lowercase(Locale.ROOT).endsWith(".vtt")) {
                        exportVttLauncher.launch("$baseName.vtt")
                    } else {
                        exportSrtLauncher.launch("$baseName.srt")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Export adjusted subtitles") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Subtitle size", modifier = Modifier.alignByBaseline())
                OutlinedButton(onClick = { subtitleSizeIndex = (subtitleSizeIndex + 1) % subtitleSizes.size }) {
                    Text(listOf("Small", "Normal", "Large", "Extra large")[subtitleSizeIndex])
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Subtitle appearance", modifier = Modifier.alignByBaseline())
                OutlinedButton(onClick = { subtitleStyleIndex = (subtitleStyleIndex + 1) % subtitleStyles.size }) {
                    Text(subtitleStyles[subtitleStyleIndex])
                }
            }
            subtitleStatus?.let { Text(it, style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
        }
    }
}

private suspend fun createShiftedSubtitle(
    context: android.content.Context,
    source: android.net.Uri,
    offsetMs: Int
): File = withContext(Dispatchers.IO) {
    val original = context.contentResolver.openInputStream(source)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        ?: error("Unable to read subtitle file")
    // Accept both SRT (HH:MM:SS,mmm) and WebVTT
    // (HH:MM:SS.mmm or MM:SS.mmm) timestamps.
    val timestamp = Regex("""(?<![\d:])(?:(\d{2,}):)?(\d{2}):(\d{2})[,.](\d{3})(?!\d)""")
    val shifted = timestamp.replace(original) { match ->
        val parts = match.groupValues
        val hadHours = parts[1].isNotEmpty()
        val hours = parts[1].toLongOrNull() ?: 0L
        val minutes = parts[2].toLong()
        val seconds = parts[3].toLong()
        val millis = parts[4].toLong()
        val total = ((hours * 3600 + minutes * 60 + seconds) * 1000 + millis + offsetMs)
            .coerceAtLeast(0L)
        val outHours = total / 3_600_000
        val outMinutes = (total / 60_000) % 60
        val outSeconds = (total / 1000) % 60
        val outMillis = total % 1000
        if (hadHours || outHours > 0) {
            String.format(Locale.ROOT, "%02d:%02d:%02d%s%03d", outHours, outMinutes, outSeconds, if (match.value.contains(",")) "," else ".", outMillis)
        } else {
            String.format(Locale.ROOT, "%02d:%02d%s%03d", outMinutes, outSeconds, if (match.value.contains(",")) "," else ".", outMillis)
        }
    }
    val extension = if (source.lastPathSegment.orEmpty().lowercase(Locale.ROOT).endsWith(".vtt")) "vtt" else "srt"
    val output = File(context.cacheDir, "subtitle_shifted_${offsetMs}_${source.lastPathSegment.hashCode()}.$extension")
    output.writeText(shifted, Charsets.UTF_8)
    output
}

private fun subtitleCaptionStyle(index: Int): CaptionStyleCompat = when (index) {
    1 -> CaptionStyleCompat(Color.YELLOW, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null)
    2 -> CaptionStyleCompat(Color.WHITE, Color.BLACK, Color.BLACK, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, null)
    else -> CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null)
}
