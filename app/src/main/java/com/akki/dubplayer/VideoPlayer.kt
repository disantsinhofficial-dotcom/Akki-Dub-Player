package com.akki.dubplayer

import androidx.compose.foundation.layout.*
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import kotlinx.coroutines.delay

@Composable
fun VideoPlayer(
    videoUri: android.net.Uri,
    subtitleUri: android.net.Uri? = null,
    onChooseSubtitle: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("playback_positions", 0) }
    val player = remember(context) { ExoPlayer.Builder(context).build() }
    var speedIndex by remember { mutableIntStateOf(2) }
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    val positionKey = remember(videoUri) { videoUri.toString() }

    LaunchedEffect(player, videoUri, subtitleUri) {
        val itemBuilder = MediaItem.Builder().setUri(videoUri)
        if (subtitleUri != null) {
            val name = subtitleUri.lastPathSegment.orEmpty().lowercase()
            val mime = if (name.endsWith(".vtt")) "text/vtt" else "application/x-subrip"
            itemBuilder.setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                    .setMimeType(mime)
                    .setLanguage("und")
                    .setLabel("External subtitles")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            ))
        }
        player.setMediaItem(itemBuilder.build())
        player.prepare()
        val savedPosition = preferences.getLong(positionKey, 0L)
        if (savedPosition > 0L) player.seekTo(savedPosition)
        player.playWhenReady = true
    }

    LaunchedEffect(player, positionKey) {
        while (true) {
            if (player.isPlaying && player.currentPosition > 0L) {
                preferences.edit().putLong(positionKey, player.currentPosition).apply()
            }
            delay(2000)
        }
    }

    DisposableEffect(player, positionKey) {
        onDispose {
            if (player.currentPosition > 0L) {
                preferences.edit().putLong(positionKey, player.currentPosition).apply()
            }
            player.release()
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
            update = { it.player = player }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            OutlinedButton(Modifier.weight(1f), onClick = {
                speedIndex = (speedIndex + 1) % speeds.size
                player.setPlaybackSpeed(speeds[speedIndex])
            }, modifier = Modifier.weight(1f)) { Text("Speed: ${speeds[speedIndex]}x") }
        }
    }
}
