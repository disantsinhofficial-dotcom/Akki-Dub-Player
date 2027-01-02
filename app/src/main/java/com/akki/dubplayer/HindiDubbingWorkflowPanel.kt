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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
    var intermediateAacUri by remember(sourceVideoUri) { mutableStateOf<Uri?>(null) }
    var outputMp4Uri by remember(sourceVideoUri) { mutableStateOf<Uri?>(null) }
    var exporting by remember(sourceVideoUri) { mutableStateOf(false) }
    var exportJob by remember(sourceVideoUri) { mutableStateOf<Job?>(null) }
    val intermediateAacPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mp4")
    ) { uri ->
        if (uri != null) {
            intermediateAacUri = uri
            progress = "Temporary audio destination selected. Now choose the final MP4 location."
        }
    }
    val outputMp4Picker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("video/mp4")
    ) { uri ->
        if (uri != null) {
            outputMp4Uri = uri
            progress = "MP4 destination selected. Ready to generate and export."
        }
    }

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
                prepared?.let { ready ->
                    Text(
                        "Ready for speech generation: ${ready.voiceRequests.size} dialogue lines.",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = { intermediateAacPicker.launch("akki-dub-temporary.m4a") },
                        enabled = !exporting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (intermediateAacUri == null) "Choose temporary audio destination" else "Change temporary audio destination") }
                    OutlinedButton(
                        onClick = { outputMp4Picker.launch("Akki-Dubbed-Movie.mp4") },
                        enabled = !exporting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (outputMp4Uri == null) "Choose final MP4 save location" else "Change final MP4 save location") }
                    Button(
                        onClick = {
                            val temporaryAudio = intermediateAacUri
                            val outputVideo = outputMp4Uri
                            if (temporaryAudio != null && outputVideo != null) {
                                exportJob = scope.launch {
                                    exporting = true
                                    val ttsEngine = AndroidHindiTtsEngine(context.applicationContext, requireOfflineVoice = true)
                                    try {
                                        val request = DubbingExportRequest(
                                            sourceVideoUri = sourceVideoUri.toString(),
                                            intermediateAacUri = temporaryAudio.toString(),
                                            outputMp4Uri = outputVideo.toString()
                                        )
                                        HindiDubbingMovieExportWorkflow().generateAndExport(
                                            context = context,
                                            project = ready.project,
                                            requests = ready.voiceRequests,
                                            engine = ttsEngine,
                                            exportRequest = request,
                                            onProgress = { completed, total ->
                                                progress = "Generating Hindi speech: $completed / $total"
                                            },
                                            onExportStarting = {
                                                progress = "Mixing original audio and Hindi dialogue, then exporting MP4…"
                                            },
                                            onExportCompleted = {
                                                progress = "Dubbed MP4 successfully saved."
                                            }
                                        )
                                    } catch (cancelled: CancellationException) {
                                        progress = "Hindi dubbing export cancelled."
                                        throw cancelled
                                    } catch (error: Exception) {
                                        progress = error.message ?: "Hindi dubbing export failed."
                                    } finally {
                                        ttsEngine.close()
                                        exporting = false
                                        exportJob = null
                                    }
                                }
                            }
                        },
                        enabled = !exporting && intermediateAacUri != null && outputMp4Uri != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (exporting) "Generating and exporting…" else "Generate Hindi speech and export MP4") }
                    if (exporting) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator()
                            Text("Please keep the app open while the movie is being exported.")
                        }
                        OutlinedButton(onClick = { exportJob?.cancel() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Cancel export")
                        }
                    }
                    Text(
                        "The temporary M4A is removed automatically after export. The final MP4 is saved to the location you choose.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = {
                            analysis = null
                            prepared = null
                            intermediateAacUri = null
                            outputMp4Uri = null
                            progress = "Ready to analyze selected movie."
                        },
                        enabled = !exporting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Analyze another movie") }
                }
            }
            Text(progress, style = MaterialTheme.typography.bodySmall)
        }
    }
}
