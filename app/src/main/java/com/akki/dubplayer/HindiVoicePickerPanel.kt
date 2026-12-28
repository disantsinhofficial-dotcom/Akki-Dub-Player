package com.akki.dubplayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Lists Hindi voices installed in Android and previews/persists the chosen voice. */
@Composable
fun HindiVoicePickerPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("dub_player_voice", 0) }
    val engine = remember(context) { AndroidHindiTtsEngine(context.applicationContext, requireOfflineVoice = true) }
    val scope = rememberCoroutineScope()
    val voices = remember { mutableStateListOf<HindiVoiceProfile>() }
    var selectedId by remember(preferences) {
        mutableStateOf(preferences.getString("selected_hindi_voice_id", null))
    }
    var loading by remember { mutableStateOf(true) }
    var previewing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Checking installed offline Hindi voices…") }

    DisposableEffect(engine) {
        onDispose { engine.close() }
    }

    LaunchedEffect(engine) {
        runCatching { engine.availableVoices() }
            .onSuccess { found ->
                voices.clear()
                voices.addAll(found)
                if (selectedId !in found.map { it.id }) {
                    selectedId = found.firstOrNull()?.id
                    preferences.edit().putString("selected_hindi_voice_id", selectedId).apply()
                }
                status = if (found.isEmpty()) {
                    "No offline Hindi voice found. Install/download a Hindi voice in your phone's Text-to-speech settings."
                } else {
                    "Choose a voice and tap Preview to hear it."
                }
            }
            .onFailure { error ->
                status = "Could not load Hindi voices: ${error.message ?: "TTS unavailable"}"
            }
        loading = false
    }

    val selectedVoice = voices.firstOrNull { it.id == selectedId }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Hindi character voice", style = MaterialTheme.typography.titleLarge)
            Text("Offline voices installed on this phone", style = MaterialTheme.typography.bodySmall)
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Loading voices…")
                }
            } else if (voices.isEmpty()) {
                Text(status, style = MaterialTheme.typography.bodyMedium)
            } else {
                voices.forEach { voice ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedId == voice.id,
                            onClick = {
                                selectedId = voice.id
                                preferences.edit().putString("selected_hindi_voice_id", voice.id).apply()
                                status = "Selected ${voice.id}"
                            }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(voice.id, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${voice.languageTag} • ${voice.style} quality",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                Button(
                    onClick = {
                        val voice = selectedVoice ?: return@Button
                        scope.launch {
                            previewing = true
                            status = "Playing Hindi voice preview…"
                            runCatching { engine.preview(voice) }
                                .onSuccess { status = "Preview finished. Selected voice: ${voice.id}" }
                                .onFailure { status = "Preview failed: ${it.message ?: "TTS error"}" }
                            previewing = false
                        }
                    },
                    enabled = selectedVoice != null && !previewing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (previewing) "Playing preview…" else "Preview selected voice")
                }
                OutlinedButton(
                    onClick = {
                        loading = true
                        scope.launch {
                            runCatching { engine.availableVoices() }
                                .onSuccess {
                                    voices.clear()
                                    voices.addAll(it)
                                    status = if (it.isEmpty()) "No offline Hindi voice found." else "Voice list refreshed."
                                    if (selectedId !in it.map { voice -> voice.id }) {
                                        selectedId = it.firstOrNull()?.id
                                        preferences.edit().putString("selected_hindi_voice_id", selectedId).apply()
                                    }
                                }
                                .onFailure { status = "Could not refresh voices: ${it.message ?: "TTS unavailable"}" }
                            loading = false
                        }
                    },
                    enabled = !loading && !previewing,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Refresh installed voices") }
                Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
