package com.davealone69.githubboss.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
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
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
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
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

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

private data class WorkerCredentials(
    val baseUrl: String,
    val token: String
)

/** Stores the worker token encrypted with a non-exportable Android Keystore key. */
private class WorkerCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("local_worker_credentials", Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generator.generateKey()
        }
        return keyStore.getKey(KEY_ALIAS, null) as SecretKey
    }

    fun save(baseUrl: String, token: String) {
        require(token.isNotBlank()) { "Worker access token is required" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(token.trim().toByteArray(Charsets.UTF_8))
        val persisted = prefs.edit()
            .putString(KEY_BASE_URL, baseUrl.trim().trimEnd('/'))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_TOKEN, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .commit()
        check(persisted) { "Could not persist encrypted worker credentials" }
    }

    fun load(): WorkerCredentials? {
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        val ivText = prefs.getString(KEY_IV, null) ?: return null
        val tokenText = prefs.getString(KEY_TOKEN, null) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(ivText, Base64.NO_WRAP)
            val encrypted = Base64.decode(tokenText, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            val token = String(cipher.doFinal(encrypted), Charsets.UTF_8)
            WorkerCredentials(baseUrl, token).takeIf { token.isNotBlank() }
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_ALIAS = "build_now_local_worker_token"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_IV = "token_iv"
        private const val KEY_TOKEN = "token_ciphertext"
    }
}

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
        require(uri.port == 8787 && uri.encodedPath.isNullOrEmpty() && uri.query == null && uri.fragment == null) {
            "Worker address must be the local service root on port 8787"
        }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.MINUTES)
        .build()

    private fun request(path: String, method: String = "GET", body: String? = null): String {
        require(token.isNotBlank()) { "Worker access token is required" }
        val builder = Request.Builder()
            .url(baseUrl + path)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer ${token.trim()}")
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
                    detail?.takeIf { it.isNotBlank() } ?: "Worker returned HTTP ${response.code}: $text"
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

    fun submitBuild(repository: String, task: String, ref: String, projectDir: String): WorkerBuild {
        val repo = repository.trim()
        require(repo.startsWith("https://") && Uri.parse(repo).host in setOf("github.com", "www.github.com")) {
            "Enter a valid HTTPS GitHub repository URL"
        }
        require(task in SUPPORTED_BUILD_TASKS) { "Choose one of the supported Gradle tasks" }
        val branchRef = ref.trim()
        require(branchRef.isEmpty() || (
            branchRef.length <= 240 &&
                branchRef.matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]*")) &&
                !branchRef.contains("..") && !branchRef.endsWith("/")
            )) { "Branch or tag contains unsupported characters" }
        val root = projectDir.trim().trim('/')
        require(root.isEmpty() || (
            root.length <= 240 &&
                root.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
                root.matches(Regex("[A-Za-z0-9._/-]+"))
            )) { "Project directory must be a safe relative path inside the repository" }
        val payload = JSONObject()
            .put("repository", repo)
            .put("task", task)
            .apply {
                if (branchRef.isNotEmpty()) put("ref", branchRef)
                if (root.isNotEmpty()) put("project_dir", root)
            }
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

    fun getBuildLog(jobId: String): String {
        require(jobId.matches(Regex("[0-9a-fA-F-]{36}"))) { "Worker returned an invalid build ID" }
        val raw = request("/v1/builds/$jobId/log")
        val json = runCatching { JSONObject(raw) }.getOrNull()
        return json?.optString("log")?.takeIf { it.isNotBlank() } ?: raw
    }

    fun downloadArtifact(jobId: String, artifact: WorkerArtifact): String {
        require(artifact.name.isNotBlank() && File(artifact.name).name == artifact.name) {
            "Worker returned an unsafe artifact filename"
        }
        require(artifact.sha256.matches(Regex("[0-9a-fA-F]{64}"))) {
            "Worker did not provide a valid SHA-256 for ${artifact.name}"
        }

        val encodedName = Uri.encode(artifact.name)
        val request = Request.Builder()
            .url("$baseUrl/v1/artifacts/$jobId/$encodedName")
            .header("Authorization", "Bearer ${token.trim()}")
            .header("Accept", "application/octet-stream")
            .get()
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "Artifact download failed for ${artifact.name}: HTTP ${response.code}"
                )
            }
            val body = response.body ?: throw IllegalStateException("Artifact response was empty")
            val digest = MessageDigest.getInstance("SHA-256")
            var bytesWritten = 0L

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, artifact.name)
                    put(
                        MediaStore.MediaColumns.MIME_TYPE,
                        if (artifact.type.equals("apk", true)) {
                            "application/vnd.android.package-archive"
                        } else {
                            "application/octet-stream"
                        }
                    )
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Build Now"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create the Downloads entry for ${artifact.name}")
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
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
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
                "Size verification failed for ${artifact.name}: expected ${artifact.size}, received $actualSize"
            )
        }
        if (!actualHash.equals(artifact.sha256, ignoreCase = true)) {
            throw IllegalStateException(
                "SHA-256 verification failed for ${artifact.name}. The downloaded file was discarded."
            )
        }
    }
}

private fun ensureBuildNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                BUILD_CHANNEL_ID,
                "Build Now",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }
}

private fun notifyBuildFinished(context: Context, successful: Boolean, detail: String) {
    if (
        Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) return
    ensureBuildNotificationChannel(context)
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val notification = NotificationCompat.Builder(context, BUILD_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle(if (successful) "Phone build completed" else "Phone build failed")
        .setContentText(detail.take(180))
        .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
    manager.notify(BUILD_RESULT_NOTIFICATION_ID, notification)
}

class LocalBuildPollingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val jobId = inputData.getString("jobId")
            ?: return Result.failure(workDataOf("message" to "Missing build ID"))
        val credentials = WorkerCredentialStore(applicationContext).load()
            ?: return Result.failure(workDataOf("message" to "Saved worker credentials are unavailable. Test the worker again."))

        val client = LocalBuildClient(applicationContext, credentials.baseUrl, credentials.token)
        val deadline = System.currentTimeMillis() + 80L * 60L * 1000L

        try {
            setForeground(foregroundInfo("Waiting for the Termux worker..."))
            while (System.currentTimeMillis() < deadline) {
                if (isStopped) return Result.failure(workDataOf("message" to "Build monitoring was stopped"))
                val build = withContext(Dispatchers.IO) { client.getBuild(jobId) }
                val detail = "Build $jobId: ${build.status}"
                setProgress(workDataOf("status" to build.status, "message" to detail))
                setForeground(foregroundInfo(detail))

                when (build.status) {
                    "success" -> {
                        if (build.artifacts.isEmpty()) {
                            val message = "Worker reported success but returned no APK/AAB artifacts"
                            notifyBuildFinished(applicationContext, false, message)
                            return Result.failure(workDataOf("message" to message))
                        }
                        val saved = mutableListOf<String>()
                        for ((index, artifact) in build.artifacts.withIndex()) {
                            val progress = "Downloading ${index + 1}/${build.artifacts.size}: ${artifact.name}"
                            setProgress(workDataOf("status" to "downloading", "message" to progress))
                            setForeground(foregroundInfo(progress))
                            val location = withContext(Dispatchers.IO) {
                                client.downloadArtifact(jobId, artifact)
                            }
                            saved += "${artifact.name} → $location"
                        }
                        val summary = saved.joinToString("\n")
                        val message = "Build completed. ${saved.size} APK/AAB artifact(s) downloaded and SHA-256 verified."
                        notifyBuildFinished(applicationContext, true, message)
                        return Result.success(
                            workDataOf(
                                "status" to "success",
                                "message" to message,
                                "artifactSummary" to summary
                            )
                        )
                    }
                    "failed", "cancelled", "timed_out" -> {
                        val message = build.error ?: "Worker build ended with status ${build.status}"
                        notifyBuildFinished(applicationContext, false, message)
                        return Result.failure(workDataOf("status" to build.status, "message" to message))
                    }
                }
                delay(3000)
            }
            val message = "Build monitoring timed out after 80 minutes"
            notifyBuildFinished(applicationContext, false, message)
            return Result.failure(workDataOf("message" to message))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (networkError: IOException) {
            setProgress(workDataOf("status" to "retrying", "message" to "Network interrupted. Build monitoring will retry."))
            return Result.retry()
        } catch (error: Exception) {
            val message = error.message ?: "Build monitoring failed"
            notifyBuildFinished(applicationContext, false, message)
            return Result.failure(workDataOf("message" to message))
        }
    }

    private fun foregroundInfo(message: String): ForegroundInfo {
        ensureBuildNotificationChannel(applicationContext)
        val notification = NotificationCompat.Builder(applicationContext, BUILD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Build Now is working")
            .setContentText(message.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                BUILD_FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(BUILD_FOREGROUND_NOTIFICATION_ID, notification)
        }
    }
}

private val SUPPORTED_BUILD_TASKS = setOf(
    "assembleDebug", "assembleRelease", "bundleDebug", "bundleRelease"
)
private const val BUILD_CHANNEL_ID = "build_now"
private const val BUILD_RESULT_NOTIFICATION_ID = 4107
private const val BUILD_FOREGROUND_NOTIFICATION_ID = 4108

@Composable
fun LocalBuildScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialStore = remember(context.applicationContext) {
        WorkerCredentialStore(context.applicationContext)
    }
    val savedCredentials = remember { credentialStore.load() }
    val workManager = remember(context.applicationContext) {
        WorkManager.getInstance(context.applicationContext)
    }
    val jobPreferences = remember(context.applicationContext) {
        context.getSharedPreferences("local_build_state", Context.MODE_PRIVATE)
    }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    var baseUrl by remember { mutableStateOf(savedCredentials?.baseUrl ?: "http://127.0.0.1:8787") }
    var token by remember { mutableStateOf(savedCredentials?.token.orEmpty()) }
    var repository by remember { mutableStateOf("") }
    var ref by remember { mutableStateOf("") }
    var projectDir by remember { mutableStateOf("") }
    var task by remember { mutableStateOf("assembleDebug") }
    var status by remember { mutableStateOf("Worker not checked") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var jobId by remember { mutableStateOf(jobPreferences.getString("last_job_id", null)) }
    var observedWork by remember { mutableStateOf<WorkInfo?>(null) }

    LaunchedEffect(Unit) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(jobId) {
        val id = jobId ?: return@LaunchedEffect
        val uniqueName = "local-build-$id"
        while (true) {
            val info = runCatching {
                withContext(Dispatchers.IO) {
                    workManager.getWorkInfosForUniqueWork(uniqueName).get().firstOrNull()
                }
            }.getOrNull()
            observedWork = info
            if (info?.state?.isFinished == true) break
            delay(1000)
        }
    }

    fun currentClient(): LocalBuildClient =
        LocalBuildClient(context.applicationContext, baseUrl, token)

    val workMessage = when (observedWork?.state) {
        WorkInfo.State.ENQUEUED -> observedWork?.progress?.getString("message") ?: "Build queued for background monitoring"
        WorkInfo.State.RUNNING -> observedWork?.progress?.getString("message") ?: "Build is running on this phone"
        WorkInfo.State.SUCCEEDED -> observedWork?.outputData?.getString("message") ?: "Build completed"
        WorkInfo.State.FAILED -> observedWork?.outputData?.getString("message") ?: "Build failed"
        WorkInfo.State.CANCELLED -> "Build monitoring was cancelled"
        WorkInfo.State.BLOCKED -> "Build is waiting for another job"
        else -> null
    }
    val artifactSummary = observedWork?.outputData?.getString("artifactSummary").orEmpty()
    val workActive = observedWork?.state == WorkInfo.State.ENQUEUED ||
        observedWork?.state == WorkInfo.State.RUNNING ||
        observedWork?.state == WorkInfo.State.BLOCKED

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Build Now", style = MaterialTheme.typography.headlineSmall)
        Text("Builds run on this phone through the authenticated Termux worker. GitHub Actions are not used for these jobs.")
        OutlinedTextField(
            value = baseUrl,
            onValueChange = {
                baseUrl = it
                connected = false
            },
            label = { Text("Worker address") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = token,
            onValueChange = {
                token = it
                connected = false
            },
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
                            withContext(Dispatchers.IO) { credentialStore.save(baseUrl, token) }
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
            value = ref,
            onValueChange = { ref = it },
            label = { Text("Branch or tag (optional)") },
            placeholder = { Text("main") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = projectDir,
            onValueChange = { projectDir = it },
            label = { Text("Project directory (optional)") },
            placeholder = { Text("android/app or repository root") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Text("Gradle task")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(
                listOf("assembleDebug", "assembleRelease"),
                listOf("bundleDebug", "bundleRelease")
            ).forEach { rowOptions ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowOptions.forEach { option ->
                        FilterChip(
                            selected = task == option,
                            onClick = { task = option },
                            label = {
                                Text(
                                    (if (option.startsWith("bundle")) "AAB " else "APK ") +
                                        option.removePrefix("assemble").removePrefix("bundle")
                                )
                            }
                        )
                    }
                }
            }
        }
        Text("Build APK or AAB from the selected branch/tag and optional project subdirectory.")
        Button(
            enabled = !busy && !workActive && connected && repository.startsWith("https://") &&
                task in SUPPORTED_BUILD_TASKS,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    busy = true
                    status = "Submitting build to this phone..."
                    try {
                        val worker = currentClient()
                        val submitted = withContext(Dispatchers.IO) {
                            worker.submitBuild(repository, task, ref, projectDir)
                        }
                        val submittedId = submitted.id
                        require(submittedId.matches(Regex("[0-9a-fA-F-]{36}"))) {
                            "Worker accepted the request but returned an invalid build ID"
                        }
                        withContext(Dispatchers.IO) { credentialStore.save(baseUrl, token) }
                        val request = OneTimeWorkRequestBuilder<LocalBuildPollingWorker>()
                            .setInputData(workDataOf("jobId" to submittedId))
                            .addTag("build-now")
                            .build()
                        workManager.enqueueUniqueWork(
                            "local-build-$submittedId",
                            ExistingWorkPolicy.KEEP,
                            request
                        )
                        check(jobPreferences.edit().putString("last_job_id", submittedId).commit()) {
                            "Build was submitted, but its local tracking ID could not be saved"
                        }
                        observedWork = null
                        jobId = submittedId
                        status = "Build queued. You can switch apps; background monitoring and artifact delivery are active."
                        output = submitted.raw
                    } catch (error: Exception) {
                        status = error.message ?: "Build request failed"
                    } finally {
                        busy = false
                    }
                }
            }
        ) { Text(if (busy) "Submitting..." else "Build on this phone") }

        if (busy || workActive) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Text(workMessage ?: status, style = MaterialTheme.typography.bodyMedium)
        if (!jobId.isNullOrBlank()) {
            Text("Build ID: $jobId", style = MaterialTheme.typography.labelSmall)
        }
        if (artifactSummary.isNotBlank()) {
            Text("Verified downloads", style = MaterialTheme.typography.titleSmall)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    artifactSummary,
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    style = MaterialTheme.typography.bodySmall
                )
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
            "APK/AAB files are saved to Downloads/Build Now and checked against the worker's reported size and SHA-256. WorkManager keeps the build monitor running with a foreground notification while you use other apps. Notification permission is needed for the completion alert.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        BuildDoctorPanel(jobId = jobId, onFetchLog = { id ->
            withContext(Dispatchers.IO) { currentClient().getBuildLog(id) }
        })
    }
}
