package com.davealone69.githubboss.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.davealone69.githubboss.data.LocalBuildClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS = "local_build_worker"
private const val KEY_URL = "url"
private const val KEY_TOKEN = "token"

@Composable
fun LocalBuildScreen(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val client = remember { LocalBuildClient() }
    val scope = rememberCoroutineScope()

    var workerUrl by remember { mutableStateOf(prefs.getString(KEY_URL, "http://127.0.0.1:8787") ?: "http://127.0.0.1:8787") }
    var workerToken by remember { mutableStateOf(prefs.getString(KEY_TOKEN, "") ?: "") }
    var repository by remember { mutableStateOf("") }
    var task by remember { mutableStateOf("assembleDebug") }
    var busy by remember { mutableStateOf(false) }
    var healthText by remember { mutableStateOf("Not checked") }
    var statusText by remember { mutableStateOf("Connect to your Termux worker to see its capabilities.") }
    var jobsText by remember { mutableStateOf("No jobs loaded yet.") }
    var message by remember { mutableStateOf("") }
    var activeJobId by remember { mutableStateOf<String?>(null) }

    fun saveSettings() {
        prefs.edit().putString(KEY_URL, workerUrl.trim())
            .putString(KEY_TOKEN, workerToken.trim()).apply()
    }

    fun refreshWorker() {
        scope.launch {
            busy = true
            saveSettings()
            val health = withContext(Dispatchers.IO) { client.health(workerUrl, workerToken) }
            healthText = if (health.ok) "ONLINE · HTTP ${health.httpCode}" else "OFFLINE · ${health.error ?: "No response"}"
            if (health.ok) {
                val status = withContext(Dispatchers.IO) { client.status(workerUrl, workerToken) }
                statusText = if (status.ok) LocalBuildClient.pretty(status.body) else status.error ?: "Status unavailable"
                val jobs = withContext(Dispatchers.IO) { client.builds(workerUrl, workerToken) }
                jobsText = if (jobs.ok) LocalBuildClient.pretty(jobs.body) else jobs.error ?: "Jobs unavailable"
                message = if (status.ok && jobs.ok) "Worker connected. Build execution is local to this phone." else "Worker is reachable, but one or more API endpoints failed."
            } else {
                statusText = "Worker status unavailable until /healthz responds."
                message = health.error ?: "Start the Termux worker and retry."
            }
            busy = false
        }
    }

    fun startWorkerIfNeeded() {
        scope.launch {
            val health = withContext(Dispatchers.IO) { client.health(workerUrl, workerToken) }
            if (health.ok) {
                healthText = "ONLINE · HTTP ${health.httpCode}"
                message = "Termux worker is already running."
            } else {
                launchTermuxWorker(context)
                message = "Start requested. Checking the worker…"
                delay(1500)
                refreshWorker()
            }
        }
    }

    LaunchedEffect(Unit) {
        val initialHealth = withContext(Dispatchers.IO) { client.health(workerUrl, workerToken) }
        if (!initialHealth.ok) {
            launchTermuxWorker(context)
            delay(1500)
        }
        refreshWorker()
    }

    LaunchedEffect(activeJobId) {
        val id = activeJobId ?: return@LaunchedEffect
        while (true) {
            delay(5000)
            val result = withContext(Dispatchers.IO) { client.builds(workerUrl, workerToken) }
            if (result.ok) {
                jobsText = LocalBuildClient.pretty(result.body)
                val state = runCatching {
                    val jobs = JSONObject(result.body).optJSONArray("builds") ?: JSONArray()
                    (0 until jobs.length()).asSequence()
                        .mapNotNull { jobs.optJSONObject(it) }
                        .firstOrNull { it.optString("id") == id }
                        ?.optString("status").orEmpty().lowercase()
                }.getOrDefault("")
                if (listOf("success", "succeeded", "complete", "completed", "failed", "error", "cancelled", "canceled").any { state.contains(it) }) {
                    message = "Job $id finished: $state"
                    activeJobId = null
                    break
                }
            } else {
                message = result.error ?: "Could not refresh jobs for $id"
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("Back to GitHub login") }
        }
        Text("Local Android Build Engine", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Build APKs and AABs on this phone using the Termux worker. GitHub supplies the source; Gradle runs locally on this phone. The worker currently builds its repository default branch.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Worker connection", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = workerUrl, onValueChange = { workerUrl = it },
                    label = { Text("Worker URL") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = workerToken, onValueChange = { workerToken = it },
                    label = { Text("Worker token from ~/.config/emulator-worker/token") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
                )
                Text("Health: $healthText", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { refreshWorker() }, enabled = !busy) {
                        if (busy) CircularProgressIndicator()
                        else {
                            androidx.compose.material3.Icon(Icons.Default.Refresh, contentDescription = null)
                            Text(" Connect")
                        }
                    }
                    OutlinedButton(onClick = { startWorkerIfNeeded() }) { Text("Start Termux worker") }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("New build", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = repository, onValueChange = { repository = it },
                    label = { Text("Git repository HTTPS URL") },
                    placeholder = { Text("https://github.com/owner/project.git") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = task, onValueChange = { task = it }, label = { Text("Gradle task") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Worker tasks: assembleDebug, assembleRelease, bundleDebug, bundleRelease", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(
                    onClick = {
                        val validUrl = repository.trim().matches(Regex("https://github\\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:\\.git)?/?"))
                        val validTask = task.trim() in setOf("assembleDebug", "assembleRelease", "bundleDebug", "bundleRelease")
                        if (!validUrl || !validTask) {
                            message = "Enter a GitHub HTTPS repository and one of the four tasks supported by this worker."
                        } else {
                            scope.launch {
                                busy = true
                                saveSettings()
                                message = "Submitting build to the local worker…"
                                val result = withContext(Dispatchers.IO) {
                                    client.build(workerUrl, workerToken, repository.trim(), task.trim())
                                }
                                busy = false
                                if (result.ok) {
                                    val json = result.json()
                                    val id = json.optString("id").ifBlank {
                                        json.optString("job_id").ifBlank { json.optString("build_id") }
                                    }
                                    message = if (id.isNotBlank() && id != "null") "Build accepted by local worker. Job: $id" else "Worker accepted the request. Response shown below."
                                    if (id.isNotBlank() && id != "null") activeJobId = id
                                    jobsText = LocalBuildClient.pretty(result.body)
                                    refreshWorker()
                                } else {
                                    message = result.error ?: "Build request failed."
                                }
                            }
                        }
                    },
                    enabled = !busy && repository.isNotBlank() && task.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    androidx.compose.material3.Icon(Icons.Default.Build, contentDescription = null)
                    Text("  BUILD ON THIS PHONE")
                }
            }
        }

        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)

        Text("Worker capabilities / status", style = MaterialTheme.typography.titleMedium)
        CodePanel(statusText)
        Text("Build jobs / latest response", style = MaterialTheme.typography.titleMedium)
        CodePanel(jobsText)

        Text(
            "Termux must be installed and its external-command permission enabled for the Start button. The worker must already be configured with Java, Android SDK and Gradle. A successful HTTP response means a job was accepted, not that an APK passed; the final job status and artifact checks must confirm that.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CodePanel(value: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(
            value,
            Modifier.fillMaxWidth().padding(12.dp),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

private fun launchTermuxWorker(context: Context) {
    val command = "cd \"\$HOME/emulator-worker\" && mkdir -p logs && nohup /data/data/com.termux/files/usr/bin/python bin/server.py > logs/server.log 2>&1 < /dev/null &"
    try {
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayListOf("-lc", command))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
        Toast.makeText(context, "Termux worker start requested. Checking health…", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Could not start Termux. Open Termux and enable external apps / RUN_COMMAND permission. ${e.message}", Toast.LENGTH_LONG).show()
    }
}
