package com.davealone69.githubboss.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Composable
fun LocalBuildScreen() {
    val scope = rememberCoroutineScope()
    val client = remember {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    var baseUrl by remember { mutableStateOf("http://127.0.0.1:8787") }
    var token by remember { mutableStateOf("") }
    var repository by remember { mutableStateOf("") }
    var task by remember { mutableStateOf("assembleDebug") }
    var status by remember { mutableStateOf("Worker not checked") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }

    fun request(path: String, method: String = "GET", body: String? = null): String {
        val builder = Request.Builder().url(baseUrl.trimEnd('/') + path)
            .header("Accept", "application/json")
        if (token.isNotBlank()) builder.header("Authorization", "Bearer ${token.trim()}")
        if (method == "POST") {
            builder.post((body ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else builder.get()
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}: $text")
            return text
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Local Android Builder", style = MaterialTheme.typography.headlineSmall)
        Text("Builds run on your phone through the Termux worker. GitHub Actions are not used for these jobs.")
        OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Worker address") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(token, { token = it }, label = { Text("Worker access token") }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && token.isNotBlank(), onClick = {
                scope.launch {
                    busy = true
                    try {
                        val result = withContext(Dispatchers.IO) { request("/v1/status") }
                        output = result
                        connected = true
                        status = "Worker authenticated and responding"
                    } catch (e: Exception) {
                        connected = false
                        status = e.message ?: "Connection failed"
                    } finally { busy = false }
                }
            }) { Text("Test worker") }
            Text(if (connected) "Connected" else "Not connected", modifier = Modifier.padding(top = 12.dp), color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
        HorizontalDivider()
        Text("Repository build", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(repository, { repository = it }, label = { Text("Git repository HTTPS URL") }, placeholder = { Text("https://github.com/owner/project.git") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(task, { task = it }, label = { Text("Gradle task") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Examples: assembleDebug, bundleRelease. The worker clones the repository and runs the selected Gradle task locally.")
        Button(
            enabled = !busy && connected && repository.startsWith("https://") && task.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    busy = true
                    status = "Submitting local build..."
                    try {
                        val payload = JSONObject().put("repository", repository.trim()).put("task", task.trim()).toString()
                        val result = withContext(Dispatchers.IO) { request("/v1/build", "POST", payload) }
                        output = result
                        val jobId = runCatching { JSONObject(result).optString("id") }.getOrNull().orEmpty()
                        status = if (jobId.isNotBlank()) "Build queued: $jobId" else "Worker accepted build"
                        if (jobId.isNotBlank()) {
                            repeat(60) {
                                delay(3000)
                                val builds = withContext(Dispatchers.IO) { request("/v1/builds") }
                                output = builds
                                if (builds.contains(jobId)) {
                                    val lower = builds.lowercase()
                                    if (lower.contains("\"status\":\"success\"") || lower.contains("\"status\": \"success\"") ||
                                        lower.contains("\"status\":\"failed\"") || lower.contains("\"status\": \"failed\"")) return@repeat
                                }
                            }
                            status = "Build submitted. Latest worker build list shown below."
                        }
                    } catch (e: Exception) {
                        status = e.message ?: "Build request failed"
                    } finally { busy = false }
                }
            }
        ) { Text(if (busy) "Working..." else "Build on this phone") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, style = MaterialTheme.typography.bodyMedium)
        Text("Worker response", style = MaterialTheme.typography.titleSmall)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
            Text(output.ifBlank { "No response yet" }, modifier = Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodySmall)
        }
        Text("Current worker protocol supports repository URL + Gradle task. Phone-storage project upload and artifact download are not exposed by the worker API yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}
