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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    var selectedVideo by remember { mutableStateOf<Uri?>(null) }
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            selectedVideo = it
        }
    }
    val colors = when (selectedTheme) {
        AppTheme.CINEMATIC -> darkColorScheme(
            primary = Color(0xFFB8C0C8),
            secondary = Color(0xFF8FA3B5),
            background = Color(0xFF202428),
            surface = Color(0xFF2B3035)
        )
        AppTheme.DARK -> darkColorScheme()
        AppTheme.LIGHT -> lightColorScheme()
    }

    MaterialTheme(colorScheme = colors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AKKI", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                        Text("Dub Player", style = MaterialTheme.typography.headlineMedium)
                    }
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
                Text("Movies in your language.", style = MaterialTheme.typography.titleMedium)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(selectedVideo?.lastPathSegment ?: "Your next movie night starts here",
                            style = MaterialTheme.typography.titleLarge)
                        Text(
                            if (selectedVideo == null) "Choose a video to begin. Hindi dubbing controls will appear in the player workflow."
                            else "Video selected. Playback and dubbing pipeline are the next integration milestone.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        ActionTile("Choose video", "Browse local files", Icons.Default.FolderOpen) {
                            videoPicker.launch(arrayOf("video/*"))
                        }
                    }
                }
                selectedVideo?.let { uri ->
                    VideoPlayer(videoUri = uri)
                }
                Text("Dubbing workspace", style = MaterialTheme.typography.titleLarge)
                ActionTile("Hindi voice", "Natural narration and character voices", Icons.Default.Language) { }
                Text("Interface theme", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeChoice("Cinematic", selectedTheme == AppTheme.CINEMATIC) { selectedTheme = AppTheme.CINEMATIC }
                    ThemeChoice("Dark", selectedTheme == AppTheme.DARK) { selectedTheme = AppTheme.DARK }
                    ThemeChoice("Light", selectedTheme == AppTheme.LIGHT) { selectedTheme = AppTheme.LIGHT }
                }
                Spacer(Modifier.height(4.dp))
                Text("Build 0.1.0 • Playback engine integration in progress",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
        }
    }
}

@Composable
private fun ActionTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, contentDescription = null)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ThemeChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier.background(
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant,
            RoundedCornerShape(50)
        ).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        style = MaterialTheme.typography.labelMedium
    )
}
