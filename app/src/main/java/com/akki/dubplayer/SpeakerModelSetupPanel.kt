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

/** Separate, optional offline speaker model installer; does not duplicate Whisper setup. */
@Composable
fun SpeakerModelSetupPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val modelDirectory = remember(context) {
        File(context.filesDir, SherpaOnnxSpeakerModelStore.MODEL_DIRECTORY)
    }
    val modelFile = remember(modelDirectory) {
        File(modelDirectory, SherpaOnnxSpeakerModelStore.MODEL_FILE_NAME)
    }
    val store = remember { SherpaOnnxSpeakerModelStore() }
    val scope = rememberCoroutineScope()
    var installed by remember(modelFile) { mutableStateOf(store.isValidModel(modelFile)) }
    var downloading by remember { mutableStateOf(false) }
    var downloaded by remember { mutableStateOf(0L) }
    var total by remember { mutableStateOf<Long?>(null) }
    var status by remember {
        mutableStateOf(if (installed) "Offline speaker model is ready." else "Install the offline speaker model to identify movie characters.")
    }
    var job by remember { mutableStateOf<Job?>(null) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Offline speaker identification", style = MaterialTheme.typography.titleLarge)
            Text(
                "Downloads a 29.6 MB English speaker-recognition model to app storage. It is verified with SHA-256 and is not bundled in the APK.",
                style = MaterialTheme.typography.bodySmall
            )
            if (downloading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator()
                    Column {
                        Text("Downloading speaker model…")
                        Text(
                            if (total != null && total!! > 0L) {
                                "${formatSpeakerModelBytes(downloaded)} / ${formatSpeakerModelBytes(total!!)}"
                            } else {
                                "${formatSpeakerModelBytes(downloaded)} downloaded"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                OutlinedButton(
                    onClick = { job?.cancel() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cancel download") }
            } else {
                Button(
                    onClick = {
                        job = scope.launch {
                            downloading = true
                            downloaded = 0L
                            total = null
                            status = "Preparing speaker model download…"
                            try {
                                val file = store.install(modelDirectory) { bytes, size ->
                                    downloaded = bytes
                                    total = size
                                }
                                installed = store.isValidModel(file)
                                status = if (installed) "Offline speaker model installed and verified."
                                else "Speaker model verification failed."
                            } catch (cancelled: CancellationException) {
                                status = "Speaker model download cancelled. Temporary files were cleaned up."
                                throw cancelled
                            } catch (error: Exception) {
                                status = "Speaker model download failed: ${error.message ?: "Unknown error"}"
                            } finally {
                                downloading = false
                                job = null
                            }
                        }
                    },
                    enabled = !installed,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (installed) "Speaker model installed" else "Install speaker model")
                }
                if (installed) {
                    OutlinedButton(
                        onClick = {
                            installed = store.isValidModel(modelFile)
                            status = if (installed) "Offline speaker model is ready."
                            else "Speaker model is missing or damaged. Install it again."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Verify model") }
                }
            }
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatSpeakerModelBytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
