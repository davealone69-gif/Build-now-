package com.davealone69.githubboss.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class WorkerReply(
    val ok: Boolean,
    val httpCode: Int,
    val body: String,
    val error: String? = null
) {
    fun json(): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
}

class LocalBuildClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    fun health(baseUrl: String, token: String) = get(baseUrl, "/healthz", token)
    fun status(baseUrl: String, token: String) = get(baseUrl, "/v1/status", token)
    fun builds(baseUrl: String, token: String) = get(baseUrl, "/v1/builds", token)

    fun build(baseUrl: String, token: String, repository: String, ref: String, task: String): WorkerReply {
        val payload = JSONObject().apply {
            put("repo_url", repository)
            put("repository_url", repository)
            put("repository", repository)
            put("repo", repository)
            put("ref", ref)
            put("task", task)
            put("gradle_task", task)
        }
        return request(baseUrl, "/v1/builds", token, "POST", payload.toString())
    }

    fun detail(baseUrl: String, token: String, id: String) =
        get(baseUrl, "/v1/builds/${id.trim()}", token)

    private fun get(baseUrl: String, path: String, token: String) =
        request(baseUrl, path, token, "GET", null)

    private fun request(baseUrl: String, path: String, token: String, method: String, body: String?): WorkerReply {
        val parsed = baseUrl.trim().toHttpUrlOrNull()
        if (parsed == null || parsed.scheme != "http" ||
            parsed.host !in setOf("127.0.0.1", "localhost") ||
            parsed.encodedPath != "/" || parsed.query != null || parsed.fragment != null ||
            parsed.username.isNotEmpty() || parsed.password.isNotEmpty()
        ) {
            return WorkerReply(false, 0, "", "For local builds, use http://127.0.0.1:8787 or http://localhost:8787")
        }
        return try {
            val target = parsed.newBuilder().addPathSegments(path.trimStart('/')).build()
            val builder = Request.Builder().url(target).header("Accept", "application/json")
            if (token.isNotBlank()) builder.header("Authorization", "Bearer ${token.trim()}")
            when (method) {
                "POST" -> builder.post((body ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType()))
                else -> builder.get()
            }
            http.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                WorkerReply(response.isSuccessful, response.code, text,
                    if (response.isSuccessful) null else "Worker returned HTTP ${response.code}: ${text.take(500)}")
            }
        } catch (e: Exception) {
            WorkerReply(false, 0, "", "${e.javaClass.simpleName}: ${e.message ?: "Connection failed"}")
        }
    }

    companion object {
        fun pretty(raw: String): String = runCatching {
            val trimmed = raw.trim()
            when {
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                else -> raw
            }
        }.getOrDefault(raw)
    }
}
