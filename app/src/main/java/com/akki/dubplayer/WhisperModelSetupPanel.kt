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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Installs the existing Sherpa-ONNX Whisper Tiny English model outside the APK.
 * The panel only manages model files; recognition remains in the existing pipeline.
 */
@Composable
fun WhisperModelSetupPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val modelRoot = remember(context) {
        File(context.filesDir, WhisperTinyEnglishModelStore.MODEL_DIRECTORY)
    }
    val store = remember { WhisperTinyEnglishModelStore() }
    val scope = rememberCoroutineScope()
    val modelFiles = remember(modelRoot) {
        WhisperTinyEnglishModelFiles(
            encoder = File(modelRoot, WhisperTinyEnglishModelStore.ENCODER_FILE),
            decoder = File(modelRoot, WhisperTinyEnglishModelStore.DECODER_FILE),
            tokens = File(modelRoot, WhisperTinyEnglishModelStore.TOKENS_FILE)
        )
    }

    var installed by remember(modelFiles) { mutableStateOf(modelFiles.isInstalled) }
    var downloading by remember { mutableStateOf(false) }
    var activeFile by remember { mutableStateOf("") }
    var downloadedBytes by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf<Long?>(null) }
    var status by remember {
        mutableStateOf(
            if (modelFiles.isInstalled) "Offline English speech model is ready."
            else "Install the model to enable on-device English speech recognition."
        )
    }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(modelFiles) {
        installed = modelFiles.isInstalled
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Offline English speech model", style = MaterialTheme.typography.titleLarge)
            Text(
                "Downloads the Whisper Tiny English model to app storage. The model is not bundled in the APK.",
                style = MaterialTheme.typography.bodySmall
            )

            if (downloading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator()
                    Column {
                        Text("Downloading ${activeFile.ifBlank { "model files" }}")
                        Text(
                            if (totalBytes != null && totalBytes!! > 0L) {
                                "${formatModelBytes(downloadedBytes)} / ${formatModelBytes(totalBytes!!)}"
                            } else {
                                "${formatModelBytes(downloadedBytes)} downloaded"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                OutlinedButton(
                    onClick = { downloadJob?.cancel() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cancel download") }
            } else {
                Button(
                    onClick = {
                        downloadJob = scope.launch {
                            downloading = true
                            downloadedBytes = 0L
                            totalBytes = null
                            activeFile = ""
                            status = "Preparing offline speech model download…"
                            try {
                                val result = store.install(modelRoot) { name, downloaded, total ->
                                    activeFile = name
                                    downloadedBytes = downloaded
                                    totalBytes = total
                                }
                                installed = result.isInstalled
                                status = if (installed) {
                                    "Offline English speech model installed successfully."
                                } else {
                                    "Model installation did not finish. Please retry."
                                }
                            } catch (cancelled: CancellationException) {
                                status = "Model download cancelled. Temporary download files were cleaned up."
                                throw cancelled
                            } catch (error: Exception) {
                                status = "Model download failed: ${error.message ?: "Unknown error"}"
                            } finally {
                                downloading = false
                                downloadJob = null
                            }
                        }
                    },
                    enabled = !downloading && !installed,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (installed) "Offline model installed" else "Install offline speech model")
                }
                if (installed) {
                    OutlinedButton(
                        onClick = {
                            installed = modelFiles.isInstalled
                            status = if (installed) "Offline English speech model is ready."
                            else "Model files are incomplete. Install again."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Check model files") }
                }
            }
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatModelBytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
