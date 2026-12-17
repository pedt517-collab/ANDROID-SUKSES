package me.capcom.smsgateway.modules.telegram

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class TelegramChat(
    val id: Long = 0L,
    val type: String? = null
)

data class TelegramMessage(
    @SerializedName("message_id") val messageId: Long = 0L,
    val chat: TelegramChat? = null,
    val text: String? = null
)

data class TelegramUpdate(
    @SerializedName("update_id") val updateId: Long = 0L,
    val message: TelegramMessage? = null
)

private data class GetUpdatesResponse(
    val ok: Boolean = false,
    val result: List<TelegramUpdate>? = null,
    @SerializedName("error_code") val errorCode: Int? = null,
    val description: String? = null
)

private data class SendMessageResponse(
    val ok: Boolean = false,
    @SerializedName("error_code") val errorCode: Int? = null,
    val description: String? = null
)

class TelegramBotClient {
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val pollingClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val sendClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun getUpdates(
        botToken: String,
        offset: Long,
        timeoutSeconds: Int = 25
    ): Result<List<TelegramUpdate>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = gson.toJson(
                mapOf(
                    "offset" to offset,
                    "timeout" to timeoutSeconds,
                    "allowed_updates" to listOf("message")
                )
            )
            val request = Request.Builder()
                .url("https://api.telegram.org/bot$botToken/getUpdates")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            pollingClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val parsedErr = runCatching {
                        gson.fromJson(rawBody, GetUpdatesResponse::class.java)
                    }.getOrNull()
                    val reason = parsedErr?.description ?: "HTTP ${response.code}"
                    error("Telegram getUpdates failed: $reason")
                }
                val parsed = gson.fromJson(rawBody, GetUpdatesResponse::class.java)
                    ?: error("Empty Telegram response")
                if (!parsed.ok) {
                    error("Telegram API error: ${parsed.description ?: parsed.errorCode ?: "unknown"}")
                }
                parsed.result.orEmpty()
            }
        }
    }

    suspend fun sendMessage(
        botToken: String,
        chatId: Long,
        text: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = gson.toJson(
                mapOf(
                    "chat_id" to chatId,
                    "text" to text.take(4096)
                )
            )
            val request = Request.Builder()
                .url("https://api.telegram.org/bot$botToken/sendMessage")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            sendClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val parsedErr = runCatching {
                        gson.fromJson(rawBody, SendMessageResponse::class.java)
                    }.getOrNull()
                    val reason = parsedErr?.description ?: "HTTP ${response.code}"
                    error("Telegram sendMessage failed: $reason")
                }
                val parsed = gson.fromJson(rawBody, SendMessageResponse::class.java)
                if (parsed?.ok != true) {
                    error("Telegram sendMessage error: ${parsed?.description ?: "unknown"}")
                }
            }
        }
    }
}
