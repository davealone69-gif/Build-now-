package com.davealone69.githubboss.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private data class WorkerArtifact(
    val name: String,
    val type: String,
    val size: Long,
    val sha256: String
)

private data class WorkerBuild(
    val id: String,
    val status: String,
    val error: String?,
    val artifacts: List<WorkerArtifact>,
    val raw: String
)

private class LocalBuildClient(
    private val context: Context,
    baseUrl: String,
    private val token: String
) {
    private val baseUrl = baseUrl.trim().trimEnd('/').also { value ->
        val uri = Uri.parse(value)
        require(uri.scheme == "http" && uri.host in setOf("127.0.0.1", "localhost")) {
            "Worker address must use http://127.0.0.1:8787 or http://localhost:8787"
        }
        require(uri.port == 8787) { "Worker must use port 8787" }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.MINUTES)
        .build()

    private fun request(path: String, method: String = "GET", body: String? = null): String {
        require(token.isNotBlank()) { "Worker access token is required" }
        val builder = Request.Builder()
            .url(baseUrl + path)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer \${token.trim()}")
        if (method == "POST") {
            builder.post(
                (body ?: "{}").toRequestBody(
                    "application/json; charset=utf-8".toMediaType()
                )
            )
        } else {
            builder.get()
        }
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(text).optString("error") }.getOrNull()
                throw IllegalStateException(
                    detail?.takeIf { it.isNotBlank() } ?: "Worker returned HTTP \${response.code}: $text"
                )
            }
            return text
        }
    }

    fun testWorker(): String {
        val status = JSONObject(request("/v1/status"))
        if (status.optString("service") != "emulator-worker") {
            throw IllegalStateException("The endpoint did not identify as the emulator-worker")
        }
        if (status.optString("build_execution") != "enabled") {
            throw IllegalStateException("Worker is responding but build execution is not enabled")
        }
        return status.toString(2)
    }

    fun submitBuild(repository: String, task: String): WorkerBuild {
        val payload = JSONObject()
            .put("repository", repository.trim())
            .put("task", task.trim())
            .toString()
        return parseBuild(request("/v1/build", "POST", payload))
    }

    fun getBuild(jobId: String): WorkerBuild {
        require(jobId.matches(Regex("[0-9a-fA-F-]{36}"))) { "Worker returned an invalid build ID" }
        return parseBuild(request("/v1/builds/$jobId"))
    }

    private fun parseBuild(raw: String): WorkerBuild {
        val json = JSONObject(raw)
        val artifactsJson = json.optJSONArray("artifacts")
        val artifacts = buildList {
            if (artifactsJson != null) {
                for (index in 0 until artifactsJson.length()) {
                    val item = artifactsJson.optJSONObject(index) ?: continue
                    add(
                        WorkerArtifact(
                            name = item.optString("name"),
                            type = item.optString("type"),
                            size = item.optLong("size", -1L),
                            sha256 = item.optString("sha256")
                        )
                    )
                }
            }
        }
        return WorkerBuild(
            id = json.optString("id"),
            status = json.optString("status").lowercase(),
            error = json.optString("error").takeIf { it.isNotBlank() && it != "null" },
            artifacts = artifacts,
            raw = json.toString(2)
        )
    }

    fun downloadArtifact(jobId: String, artifact: WorkerArtifact): String {
        require(artifact.name.isNotBlank() && File(artifact.name).name == artifact.name) {
            "Worker returned an unsafe artifact filename"
        }
        require(artifact.sha256.matches(Regex("[0-9a-fA-F]{64}"))) {
            "Worker did not provide a valid SHA-256 for \${artifact.name}"
        }

        val encodedName = Uri.encode(artifact.name)
        val request = Request.Builder()
            .url("$baseUrl/v1/artifacts/$jobId/$encodedName")
            .header("Authorization", "Bearer \${token.trim()}")
            .header("Accept", "application/octet-stream")
            .get()
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "Artifact download failed for \${artifact.name}: HTTP \${response.code}"
                )
            }
            val body = response.body ?: throw IllegalStateException("Artifact response was empty")
            val digest = MessageDigest.getInstance("SHA-256")
            var bytesWritten = 0L

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, artifact.name)
                    put(
                        MediaStore.Downloads.MIME_TYPE,
                        if (artifact.type.equals("apk", true)) {
                            "application/vnd.android.package-archive"
                        } else {
                            "application/octet-stream"
                        }
                    )
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Build Now"
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create the Downloads entry for \${artifact.name}")
                try {
                    resolver.openOutputStream(uri, "w")?.use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                                bytesWritten += count
                            }
                            output.flush()
                        }
                    } ?: throw IllegalStateException("Could not open the Downloads file")
                    verifyArtifact(artifact, bytesWritten, digest)
                    resolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                        null,
                        null
                    )
                    return uri.toString()
                } catch (error: Exception) {
                    resolver.delete(uri, null, null)
                    throw error
                }
            } else {
                val directory = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                    "Build Now"
                ).apply { mkdirs() }
                val destination = File(directory, artifact.name)
                try {
                    FileOutputStream(destination).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                                bytesWritten += count
                            }
                            output.flush()
                        }
                    }
                    verifyArtifact(artifact, bytesWritten, digest)
                    return destination.absolutePath
                } catch (error: Exception) {
                    destination.delete()
                    throw error
                }
            }
        }
    }

    private fun verifyArtifact(
        artifact: WorkerArtifact,
        actualSize: Long,
        digest: MessageDigest
    ) {
        val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
        if (artifact.size >= 0 && actualSize != artifact.size) {
            throw IllegalStateException(
                "Size verification failed for \${artifact.name}: expected \${artifact.size}, received $actualSize"
            )
        }
        if (!actualHash.equals(artifact.sha256, ignoreCase = true)) {
            throw IllegalStateException(
                "SHA-256 verification failed for \${artifact.name}. The downloaded file was discarded."
            )
        }
    }
}

private fun notifyBuildFinished(context: Context, successful: Boolean, detail: String) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channelId = "build_now_results"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                "Build Now results",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }
    if (
        Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) return

    val notification = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle(if (successful) "Phone build completed" else "Phone build failed")
        .setContentText(detail.take(180))
        .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
    manager.notify(4107, notification)
}

@Composable
fun LocalBuildScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val client = remember {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.MINUTES)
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
    var savedArtifacts by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun currentClient(): LocalBuildClient = LocalBuildClient(context.applicationContext, baseUrl, token)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Build Now", style = MaterialTheme.typography.headlineSmall)
        Text("Builds run on this phone through the authenticated Termux worker. These jobs do not use GitHub Actions.")
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Worker address") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Worker access token") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy && token.isNotBlank(),
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            val result = withContext(Dispatchers.IO) { currentClient().testWorker() }
                            output = result
                            connected = true
                            status = "Worker authenticated and build execution is enabled"
                        } catch (error: Exception) {
                            connected = false
                            status = error.message ?: "Connection failed"
                        } finally {
                            busy = false
                        }
                    }
                }
            ) { Text("Test worker") }
            Text(
                if (connected) "Connected" else "Not connected",
                modifier = Modifier.padding(top = 12.dp),
                color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        }

        HorizontalDivider()
        Text("Repository build", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = repository,
            onValueChange = { repository = it },
            label = { Text("Git repository HTTPS URL") },
            placeholder = { Text("https://github.com/owner/project.git") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = task,
            onValueChange = { task = it },
            label = { Text("Gradle task") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Text("Examples: assembleDebug, assembleRelease, bundleDebug, bundleRelease.")
        Button(
            enabled = !busy && connected && repository.startsWith("https://") && task.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    busy = true
                    savedArtifacts = emptyList()
                    status = "Submitting build to this phone..."
                    try {
                        val worker = currentClient()
                        val submitted = withContext(Dispatchers.IO) {
                            worker.submitBuild(repository, task)
                        }
                        val jobId = submitted.id
                        require(jobId.matches(Regex("[0-9a-fA-F-]{36}"))) {
                            "Worker accepted the request but returned an invalid build ID"
                        }
                        status = "Build queued: $jobId"
                        output = submitted.raw

                        val deadline = System.currentTimeMillis() + 65L * 60L * 1000L
                        var completed: WorkerBuild? = null
                        while (System.currentTimeMillis() < deadline) {
                            delay(3000)
                            val current = withContext(Dispatchers.IO) { worker.getBuild(jobId) }
                            output = current.raw
                            status = "Build $jobId: \${current.status}"
                            when (current.status) {
                                "success" -> {
                                    completed = current
                                    break
                                }
                                "failed", "cancelled", "timed_out" -> {
                                    throw IllegalStateException(
                                        current.error ?: "Worker build ended with status \${current.status}"
                                    )
                                }
                            }
                        }

                        val result = completed
                            ?: throw IllegalStateException("Build status polling timed out after 65 minutes")
                        if (result.artifacts.isEmpty()) {
                            throw IllegalStateException("Worker reported success but returned no APK/AAB artifacts")
                        }

                        val saved = mutableListOf<String>()
                        for (artifact in result.artifacts) {
                            status = "Downloading and verifying \${artifact.name}..."
                            val location = withContext(Dispatchers.IO) {
                                worker.downloadArtifact(jobId, artifact)
                            }
                            saved += "\${artifact.name} → $location"
                            savedArtifacts = saved.toList()
                        }
                        status = "Build completed. All \${saved.size} artifact(s) downloaded and SHA-256 verified."
                        output = buildString {
                            appendLine(result.raw)
                            appendLine()
                            appendLine("Verified downloads:")
                            saved.forEach { appendLine(it) }
                        }
                        notifyBuildFinished(
                            context,
                            successful = true,
                            detail = "Build completed. \${saved.size} APK/AAB artifact(s) downloaded and verified."
                        )
                    } catch (error: Exception) {
                        status = error.message ?: "Build request failed"
                        notifyBuildFinished(context, successful = false, detail = status)
                    } finally {
                        busy = false
                    }
                }
            }
        ) { Text(if (busy) "Building on this phone..." else "Build on this phone") }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, style = MaterialTheme.typography.bodyMedium)
        if (savedArtifacts.isNotEmpty()) {
            Text("Downloaded artifacts", style = MaterialTheme.typography.titleSmall)
            savedArtifacts.forEach { artifact ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        artifact,
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Text("Worker response", style = MaterialTheme.typography.titleSmall)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
            Text(
                output.ifBlank { "No response yet" },
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Text(
            "APK/AAB files are saved to Downloads/Build Now. Each download is checked against the worker's reported file size and SHA-256 before it is accepted. The build continues in the app while it remains running; Android may stop app work if the system kills the app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
