package com.akki.dubplayer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AkkiDubApp() }
    }
}

private enum class AppTheme { CINEMATIC, DARK, LIGHT }

@Composable
private fun AkkiDubApp() {
    var selectedTheme by remember { mutableStateOf(AppTheme.CINEMATIC) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val libraryPreferences = remember(context) { context.getSharedPreferences("dub_player_library", 0) }
    var selectedVideo by remember(libraryPreferences) {
        mutableStateOf(libraryPreferences.getString("last_video_uri", null)?.let(Uri::parse))
    }
    var selectedSubtitle by remember { mutableStateOf<Uri?>(null) }
    val favoritePreferences = remember(context) { context.getSharedPreferences("dub_player_favorites", 0) }
    val favoriteVideos = remember(favoritePreferences) {
        mutableStateListOf<String>().apply {
            addAll(favoritePreferences.getStringSet("video_uris", emptySet()).orEmpty())
        }
    }
    val currentVideoIsFavorite = selectedVideo?.toString()?.let { it in favoriteVideos } == true
    LaunchedEffect(selectedVideo) {
        libraryPreferences.edit().putString("last_video_uri", selectedVideo?.toString()).apply()
    }
    val audioPreferences = remember(context) { context.getSharedPreferences("dub_player_audio", 0) }
    var selectedHindiAudio by remember(audioPreferences) {
        mutableStateOf(audioPreferences.getString("selected_hindi_audio_uri", null)?.let(Uri::parse))
    }
    LaunchedEffect(selectedHindiAudio) {
        audioPreferences.edit().putString("selected_hindi_audio_uri", selectedHindiAudio?.toString()).apply()
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedVideo = it
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedHindiAudio = it
        }
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedSubtitle = it
        }
    }
    val colors = when (selectedTheme) {
        AppTheme.CINEMATIC -> darkColorScheme(primary = Color(0xFFB8C0C8), secondary = Color(0xFF8FA3B5),
            background = Color(0xFF202428), surface = Color(0xFF2B3035))
        AppTheme.DARK -> darkColorScheme()
        AppTheme.LIGHT -> lightColorScheme()
    }

    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AKKI", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                        Text("Dub Player", style = MaterialTheme.typography.headlineMedium)
                    }
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
                Text("Movies in your language.", style = MaterialTheme.typography.titleMedium)
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(selectedVideo?.lastPathSegment ?: "Your next movie night starts here",
                            style = MaterialTheme.typography.titleLarge)
                        Text(if (selectedVideo == null) "Choose a video to begin."
                            else "Video selected. Playback tools are ready below.", style = MaterialTheme.typography.bodyMedium)
                        ActionTile("Choose video", "Browse local files", Icons.Default.FolderOpen) {
                            videoPicker.launch(arrayOf("video/*"))
                        }
                    }
                }
                selectedVideo?.let { uri ->
                    VideoPlayer(videoUri = uri, subtitleUri = selectedSubtitle, externalAudioUri = selectedHindiAudio,
                        onChooseSubtitle = { subtitlePicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain")) })
                    OutlinedButton(
                        onClick = {
                            val key = uri.toString()
                            if (key in favoriteVideos) favoriteVideos.remove(key) else favoriteVideos.add(key)
                            favoritePreferences.edit().putStringSet("video_uris", favoriteVideos.toSet()).apply()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (currentVideoIsFavorite) "Remove from Watchlist" else "Add to Watchlist") }
                }
                if (favoriteVideos.isNotEmpty()) {
                    Text("My Watchlist", style = MaterialTheme.typography.titleLarge)
                    favoriteVideos.toList().forEach { savedUri ->
                        val saved = Uri.parse(savedUri)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                ActionTile(saved.lastPathSegment ?: "Saved movie", "Open from Watchlist", Icons.Default.Movie) {
                                    selectedVideo = saved
                                    selectedSubtitle = null
                                }
                            }
                            IconButton(onClick = {
                                favoriteVideos.remove(savedUri)
                                favoritePreferences.edit().putStringSet("video_uris", favoriteVideos.toSet()).apply()
                            }) {
                                Icon(Icons.Default.FolderOpen, contentDescription = "Remove from watchlist")
                            }
                        }
                    }
                }
                Text("Dubbing workspace", style = MaterialTheme.typography.titleLarge)
                selectedVideo?.let { videoUri -> HindiDubbingWorkflowPanel(sourceVideoUri = videoUri) }
                ActionTile(
                    if (selectedHindiAudio == null) "Load Hindi audio track" else "Change Hindi audio track",
                    selectedHindiAudio?.lastPathSegment ?: "Choose an external Hindi audio file",
                    Icons.Default.Language
                ) { audioPicker.launch(arrayOf("audio/*")) }
                if (selectedHindiAudio != null) {
                    TextButton(onClick = { selectedHindiAudio = null }) {
                        Text("Remove selected Hindi audio")
                    }
                }
                HindiVoicePickerPanel()
                WhisperModelSetupPanel()
                SpeakerModelSetupPanel()
                Text("Interface theme", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeChoice("Cinematic", selectedTheme == AppTheme.CINEMATIC) { selectedTheme = AppTheme.CINEMATIC }
                    ThemeChoice("Dark", selectedTheme == AppTheme.DARK) { selectedTheme = AppTheme.DARK }
                    ThemeChoice("Light", selectedTheme == AppTheme.LIGHT) { selectedTheme = AppTheme.LIGHT }
                }
                Text("Build 0.2.0 • Player tools integration in progress",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
        }
    }
}

@Composable
private fun ActionTile(title: String, subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
        .clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, contentDescription = null)
        Column { Text(title, style = MaterialTheme.typography.titleMedium); Text(subtitle, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ThemeChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(label, Modifier.background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50)).clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
}
