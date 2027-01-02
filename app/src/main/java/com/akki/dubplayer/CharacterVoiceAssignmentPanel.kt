package com.akki.dubplayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Assigns one installed offline Hindi system voice to each detected speaker. */
@Composable
fun CharacterVoiceAssignmentPanel(
    speakers: List<DubbingSpeaker>,
    onAssignmentsReady: (Map<String, HindiVoiceProfile>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("dub_player_character_voices", 0)
    }
    val engine = remember(context) {
        AndroidHindiTtsEngine(context.applicationContext, requireOfflineVoice = true)
    }
    val scope = rememberCoroutineScope()
    var voices by remember { mutableStateOf<List<HindiVoiceProfile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var previewingVoiceId by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Loading installed offline Hindi voices…") }
    val selectedIds = remember { mutableStateMapOf<String, String>() }
    val expandedSpeakerIds = remember { mutableStateMapOf<String, Boolean>() }

    DisposableEffect(engine) {
        onDispose { engine.close() }
    }

    LaunchedEffect(engine, speakers.map { it.id }) {
        loading = true
        runCatching { engine.availableVoices() }
            .onSuccess { installed ->
                voices = installed
                speakers.forEach { speaker ->
                    val saved = preferences.getString(speakerPreferenceKey(speaker.id), null)
                    val selected = saved?.takeIf { id -> installed.any { it.id == id } }
                    if (selected != null) selectedIds[speaker.id] = selected
                    else selectedIds.remove(speaker.id)
                }
                status = if (installed.isEmpty()) {
                    "No offline Hindi voice found. Install one in Android Text-to-speech settings."
                } else {
                    "Choose a Hindi voice separately for every detected character."
                }
            }
            .onFailure { status = "Could not load offline Hindi voices: ${it.message ?: "TTS unavailable"}" }
        loading = false
    }

    val completeAssignments = CharacterVoiceAssignments.resolve(
        speakers, voices, selectedIds.toMap()
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Character-wise Hindi voices", style = MaterialTheme.typography.titleLarge)
            Text("Each detected character keeps their own selected voice.", style = MaterialTheme.typography.bodySmall)

            when {
                loading -> Text("Checking installed offline Hindi voices…")
                voices.isEmpty() -> Text(status, style = MaterialTheme.typography.bodyMedium)
                speakers.isEmpty() -> Text("Run dialogue analysis to detect characters first.")
                else -> speakers.forEach { speaker ->
                    val selected = voices.firstOrNull { it.id == selectedIds[speaker.id] }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(speaker.displayName, style = MaterialTheme.typography.titleMedium)
                        androidx.compose.foundation.layout.Box {
                            OutlinedButton(
                                onClick = { expandedSpeakerIds[speaker.id] = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(selected?.let { "${it.id} • ${it.style}" } ?: "Choose Hindi voice")
                            }
                            DropdownMenu(
                                expanded = expandedSpeakerIds[speaker.id] == true,
                                onDismissRequest = { expandedSpeakerIds[speaker.id] = false }
                            ) {
                                voices.forEach { voice ->
                                    DropdownMenuItem(
                                        text = { Text("${voice.id} • ${voice.style}") },
                                        onClick = {
                                            selectedIds[speaker.id] = voice.id
                                            preferences.edit()
                                                .putString(speakerPreferenceKey(speaker.id), voice.id)
                                                .apply()
                                            expandedSpeakerIds[speaker.id] = false
                                            status = "Voice selected for ${speaker.displayName}."
                                        }
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val voice = selected ?: return@OutlinedButton
                                scope.launch {
                                    previewingVoiceId = voice.id
                                    runCatching { engine.preview(voice) }
                                        .onSuccess { status = "Preview completed for ${speaker.displayName}." }
                                        .onFailure { status = "Preview failed: ${it.message ?: "TTS error"}" }
                                    previewingVoiceId = null
                                }
                            },
                            enabled = selected != null && previewingVoiceId == null
                        ) {
                            Text(if (previewingVoiceId == selected?.id) "Playing preview…" else "Preview this character")
                        }
                    }
                }
            }

            Text(status, style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = { onAssignmentsReady(completeAssignments) },
                enabled = !loading && speakers.isNotEmpty() &&
                    completeAssignments.size == speakers.size && previewingVoiceId == null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Continue with character voices") }
        }
    }
}

private fun speakerPreferenceKey(speakerId: String): String =
    "speaker_${android.net.Uri.encode(speakerId)}"
