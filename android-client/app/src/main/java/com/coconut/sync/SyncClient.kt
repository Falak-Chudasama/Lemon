package com.coconut.sync

import com.coconut.data.OutboxOpEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.concurrent.TimeUnit

object SyncJson {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun nowUtcIso(): String = Instant.now().toString()

    fun parseJsonObject(raw: String): JsonObject = runCatching {
        json.parseToJsonElement(raw).jsonObject
    }.getOrDefault(JsonObject(emptyMap()))

    fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.content != "null" }?.content

    fun JsonObject.boolVal(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    fun JsonObject.intVal(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull ?: (this[key] as? JsonPrimitive)?.doubleOrNull?.toLong()

    fun JsonElement?.asStringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.content != "null" }?.content
}

@Serializable
data class SyncOpWire(
    val opId: String,
    val entity: String,
    val recordId: String,
    val action: String,
    val fields: JsonObject,
    val editedAt: String
)

@Serializable
data class SyncRequestWire(
    val clientId: String,
    val ops: List<SyncOpWire>,
    val includeSnapshot: Boolean = true
)

@Serializable
data class SyncOpResultWire(
    val opId: String,
    val entity: String,
    val recordId: String,
    val action: String,
    val status: String, // applied | duplicate | rejected
    val reason: String? = null
)

@Serializable
data class SyncResponseWire(
    val results: List<SyncOpResultWire> = emptyList(),
    val serverTime: String = "",
    val snapshot: JsonObject? = null
)

sealed class SyncOutcome {
    data class Success(val response: SyncResponseWire) : SyncOutcome()
    data class Offline(val reason: String) : SyncOutcome()
}

class SyncClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val healthHttp = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    private val syncHttp = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun checkHealth(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trim().trimEnd('/')}/api/system/health"
        runCatching {
            val req = Request.Builder().url(url).get().build()
            healthHttp.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun pushAndPull(
        baseUrl: String,
        clientId: String,
        pendingOps: List<OutboxOpEntity>,
        includeSnapshot: Boolean = true
    ): SyncOutcome = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isEmpty()) {
            return@withContext SyncOutcome.Offline("Server URL is empty")
        }

        val payload = SyncRequestWire(
            clientId = clientId,
            ops = pendingOps.map { op ->
                SyncOpWire(
                    opId = op.opId,
                    entity = op.entity,
                    recordId = op.recordId,
                    action = op.action,
                    fields = SyncJson.parseJsonObject(op.fieldsJson),
                    editedAt = op.editedAtIso
                )
            },
            includeSnapshot = includeSnapshot
        )

        return@withContext runCatching {
            val bodyStr = SyncJson.json.encodeToString(payload)
            val req = Request.Builder()
                .url("$cleanBase/api/sync")
                .post(bodyStr.toRequestBody(jsonMedia))
                .build()
            syncHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use SyncOutcome.Offline("HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                val decoded = SyncJson.json.decodeFromString<SyncResponseWire>(raw)
                SyncOutcome.Success(decoded)
            }
        }.getOrElse { err ->
            SyncOutcome.Offline(err.message ?: "Tailscale unreachable")
        }
    }
}
