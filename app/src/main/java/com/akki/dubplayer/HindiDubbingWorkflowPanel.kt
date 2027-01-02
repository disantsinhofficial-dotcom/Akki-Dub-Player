package com.akki.dubplayer

import android.net.Uri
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Runs the real offline analysis path for the selected movie, then hands detected
 * speakers to the existing character-wise voice picker and preparation pipeline.
 * Export is intentionally a separate next stage because it requires three SAF URIs.
 */
@Composable
fun HindiDubbingWorkflowPanel(
    sourceVideoUri: Uri,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val whisperDirectory = remember(context) {
        File(context.filesDir, WhisperTinyEnglishModelStore.MODEL_DIRECTORY)
    }
    val translationDirectory = remember(context) {
        File(context.filesDir, IndicTrans2HindiModelStore.MODEL_DIRECTORY)
    }
    val speakerDirectory = remember(context) {
        File(context.filesDir, SherpaOnnxSpeakerModelStore.MODEL_DIRECTORY)
    }
    var analyzing by remember(sourceVideoUri) { mutableStateOf(false) }
    var progress by remember(sourceVideoUri) { mutableStateOf("Ready to analyze selected movie.") }
    var analysis by remember(sourceVideoUri) { mutableStateOf<HindiDubbingAnalysisResult?>(null) }
    var prepared by remember(sourceVideoUri) { mutableStateOf<HindiDubbingPreparationResult?>(null) }
    var job by remember(sourceVideoUri) { mutableStateOf<Job?>(null) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Hindi AI dubbing", style = MaterialTheme.typography.titleLarge)
            Text(
                "Analyze the selected movie offline, identify speakers, translate dialogue, and assign a separate Hindi voice to each character.",
                style = MaterialTheme.typography.bodySmall
            )
            if (analyzing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text(progress, style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedButton(
                    onClick = { job?.cancel() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cancel analysis") }
            } else if (analysis == null) {
                Button(
                    onClick = {
                        job = scope.launch {
                            analyzing = true
                            progress = "Checking offline models…"
                            try {
                                val modelsReady = withContext(Dispatchers.IO) {
                                    WhisperTinyEnglishModelFiles(
                                        File(whisperDirectory, WhisperTinyEnglishModelStore.ENCODER_FILE),
                                        File(whisperDirectory, WhisperTinyEnglishModelStore.DECODER_FILE),
                                        File(whisperDirectory, WhisperTinyEnglishModelStore.TOKENS_FILE)
                                    ).isInstalled &&
                                        IndicTrans2HindiModelStore().isInstalled(translationDirectory) &&
                                        SherpaOnnxSpeakerModelStore().isValidModel(
                                            File(speakerDirectory, SherpaOnnxSpeakerModelStore.MODEL_FILE_NAME)
                                        )
                                }
                                check(modelsReady) {
                                    "Install the Whisper, IndicTrans2 Hindi, and offline speaker models below before analysis."
                                }

                                progress = "Loading offline speech and translation engines…"
                                val whisperFiles = WhisperTinyEnglishModelFiles(
                                    File(whisperDirectory, WhisperTinyEnglishModelStore.ENCODER_FILE),
                                    File(whisperDirectory, WhisperTinyEnglishModelStore.DECODER_FILE),
                                    File(whisperDirectory, WhisperTinyEnglishModelStore.TOKENS_FILE)
                                )
                                val transcription = SherpaWhisperSpeechTranscriptionEngine(context, whisperFiles)
                                val translation = IndicTrans2HindiTranslationEngine.open(translationDirectory, threads = 2)
                                try {
                                    val project = DubbingProject(
                                        id = UUID.randomUUID().toString(),
                                        sourceVideoUri = sourceVideoUri.toString(),
                                        targetLanguageTag = "hi-IN",
                                        mode = DubbingMode.OFFLINE
                                    )
                                    analysis = HindiDubbingPreparationPipeline().analyze(
                                        context = context,
                                        sourceVideoUri = sourceVideoUri,
                                        project = project,
                                        transcriptionEngine = transcription,
                                        diarizationEngine = OfflineSpeakerDiarizationEngineProvider().create(context),
                                        translationEngine = translation,
                                        sourceLanguageTag = "en-US"
                                    ) { stage, completed, total ->
                                        progress = "${stage.name.replace('_', ' ')} • $completed / $total"
                                    }
                                    progress = "Analysis complete. Choose a Hindi voice for each detected character."
                                } finally {
                                    transcription.close()
                                    translation.close()
                                }
                            } catch (cancelled: CancellationException) {
                                progress = "Analysis cancelled."
                                throw cancelled
                            } catch (error: Exception) {
                                progress = error.message ?: "Hindi dubbing analysis failed."
                            } finally {
                                analyzing = false
                                job = null
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Start Hindi dubbing analysis") }
            } else {
                Text("Detected characters: ${analysis!!.diarization.speakers.size}")
                Text("Translated dialogue lines: ${analysis!!.translation.dialogue.size}")
                CharacterVoiceAssignmentPanel(
                    speakers = analysis!!.project.speakers,
                    onAssignmentsReady = { assignments ->
                        runCatching {
                            HindiDubbingPreparationPipeline().assignVoices(analysis!!, assignments)
                        }.onSuccess {
                            prepared = it
                            progress = "Character voices prepared: ${it.voiceRequests.size} dialogue lines ready for Hindi speech."
                        }.onFailure {
                            progress = it.message ?: "Could not prepare character voices."
                        }
                    }
                )
                prepared?.let {
                    Text(
                        "Ready for speech generation: ${it.voiceRequests.size} dialogue lines.",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = {
                            analysis = null
                            prepared = null
                            progress = "Ready to analyze selected movie."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Analyze another time") }
                }
            }
            Text(progress, style = MaterialTheme.typography.bodySmall)
        }
    }
}
