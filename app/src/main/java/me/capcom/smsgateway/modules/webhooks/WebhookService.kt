package me.capcom.smsgateway.modules.webhooks

import com.aventrix.jnanoid.jnanoid.NanoIdUtils
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.capcom.smsgateway.data.dao.WebhookDao
import me.capcom.smsgateway.data.entities.WebhookEntity
import me.capcom.smsgateway.modules.firebase.FirestoreSyncRepository
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class WebhookService(
    private val webhookDao: WebhookDao,
    private val settings: SettingsHelper,
    private val logs: LogsService,
    private val firestoreSync: FirestoreSyncRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun list(): List<WebhookEntity> = webhookDao.getAll()

    suspend fun register(id: String?, url: String, event: String): WebhookEntity {
        val entity = WebhookEntity(
            id = id?.takeIf { it.isNotBlank() } ?: NanoIdUtils.randomNanoId(),
            url = url,
            event = event
        )
        webhookDao.insert(entity)
        if (firestoreSync.currentUserIdOrNull() != null) {
            firestoreSync.upsertWebhook(entity)
        }
        return entity
    }

    suspend fun unregister(id: String): Boolean {
        val deleted = webhookDao.deleteById(id) > 0
        if (deleted && firestoreSync.currentUserIdOrNull() != null) {
            firestoreSync.deleteWebhook(id)
        }
        return deleted
    }

    fun emit(event: String, payload: Map<String, Any?>) {
        scope.launch {
            val hooks = runCatching { webhookDao.getByEvent(event) }.getOrDefault(emptyList())
            if (hooks.isEmpty()) return@launch
            hooks.forEach { hook ->
                val bodyMap = mapOf(
                    "id" to "evt_${NanoIdUtils.randomNanoId()}",
                    "webhookId" to hook.id,
                    "event" to event,
                    "deviceId" to settings.deviceId,
                    "payload" to payload
                )
                val json = gson.toJson(bodyMap)
                val request = Request.Builder()
                    .url(hook.url)
                    .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                runCatching {
                    client.newCall(request).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            logs.log("webhooks", "WARN", "Webhook ${hook.id} returned ${resp.code}")
                        }
                    }
                }.onFailure { err ->
                    logs.log("webhooks", "ERROR", "Webhook ${hook.id} failed: ${err.message}")
                }
            }
        }
    }
}
