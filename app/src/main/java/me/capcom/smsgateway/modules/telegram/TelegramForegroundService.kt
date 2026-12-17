package me.capcom.smsgateway.modules.telegram

import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.capcom.smsgateway.R
import me.capcom.smsgateway.data.dao.MessageDao
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.events.GatewayEvent
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.messages.SmsService
import me.capcom.smsgateway.modules.notifications.NotificationsService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import org.koin.android.ext.android.inject

class TelegramForegroundService : Service() {
    private val settings: SettingsHelper by inject()
    private val notifications: NotificationsService by inject()
    private val eventBus: EventBus by inject()
    private val logs: LogsService by inject()
    private val smsService: SmsService by inject()
    private val messageDao: MessageDao by inject()
    private val telegramClient: TelegramBotClient by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var eventsJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val token = settings.telegramBotToken
        if (!settings.telegramEnabled || token.isBlank()) {
            logs.log("telegram", "WARN", "Telegram bot disabled or missing token")
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = notifications.buildForegroundNotification(
            NotificationsService.CHANNEL_GATEWAY,
            getString(R.string.notification_gateway_title),
            getString(R.string.notification_telegram_text)
        )
        startForeground(NotificationsService.NOTIFICATION_ID_TELEGRAM, notification)
        eventBus.setTelegramBotRunning(true)

        if (pollingJob?.isActive != true) {
            pollingJob = scope.launch { runPollingLoop() }
        }
        if (eventsJob?.isActive != true) {
            eventsJob = scope.launch { observeGatewayEvents() }
        }
        logs.log("telegram", "INFO", "Telegram remote control service started")
        return START_STICKY
    }

    override fun onDestroy() {
        eventBus.setTelegramBotRunning(false)
        scope.cancel()
        logs.log("telegram", "INFO", "Telegram remote control service stopped")
        super.onDestroy()
    }

    private suspend fun runPollingLoop() {
        var backoffMs = 3_000L
        while (scope.isActive) {
            val token = settings.telegramBotToken
            if (!settings.telegramEnabled || token.isBlank()) {
                stopSelf()
                break
            }

            val offset = settings.telegramLastUpdateId + 1L
            val result = telegramClient.getUpdates(token, offset = offset, timeoutSeconds = 25)
            result.onSuccess { updates ->
                backoffMs = 3_000L
                for (update in updates) {
                    if (update.updateId >= settings.telegramLastUpdateId) {
                        settings.telegramLastUpdateId = update.updateId
                    }
                    val message = update.message ?: continue
                    val chatId = message.chat?.id ?: continue
                    val text = message.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        handleIncomingCommand(token, chatId, text)
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                logs.log("telegram", "WARN", err.message ?: "Telegram polling error")
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            }
        }
    }

    private suspend fun observeGatewayEvents() {
        eventBus.events.collect { event ->
            val token = settings.telegramBotToken
            if (!settings.telegramEnabled || token.isBlank()) return@collect
            val chatIds = settings.allowedTelegramChatIds()
            if (chatIds.isEmpty()) return@collect

            when (event) {
                is GatewayEvent.SmsReceived -> {
                    if (!settings.telegramForwardIncoming) return@collect
                    val simLine = event.simNumber?.let { "SIM: $it\n" } ?: ""
                    val msg = "📩 SMS Masuk\nDari: ${event.sender}\n${simLine}Pesan:\n${event.body}"
                    chatIds.forEach { chatId ->
                        telegramClient.sendMessage(token, chatId, msg)
                    }
                }
                is GatewayEvent.MessageStateChanged -> {
                    if (event.state !in listOf("Sent", "Delivered", "Failed")) return@collect
                    val entity = messageDao.getById(event.messageId) ?: return@collect
                    if (entity.source != "telegram") return@collect
                    val statusLine = when (event.state) {
                        "Sent" -> "📤 SMS ke ${entity.phoneNumber} terkirim (Sent)."
                        "Delivered" -> "✅ SMS ke ${entity.phoneNumber} diterima (Delivered)."
                        "Failed" -> "❌ SMS ke ${entity.phoneNumber} gagal: ${entity.error ?: "Unknown error"}"
                        else -> return@collect
                    }
                    chatIds.forEach { chatId ->
                        telegramClient.sendMessage(token, chatId, statusLine)
                    }
                }
                else -> Unit
            }
        }
    }

    private suspend fun handleIncomingCommand(token: String, chatId: Long, rawText: String) {
        val allowed = settings.allowedTelegramChatIds()
        val parts = rawText.split(Regex("\\s+"), limit = 3)
        val rawCommand = parts.firstOrNull().orEmpty().substringBefore("@").lowercase()

        if (allowed.isEmpty()) {
            if (rawCommand == "/id" || rawCommand == "/start" || rawCommand == "/help") {
                telegramClient.sendMessage(
                    token,
                    chatId,
                    "Device ID: ${settings.deviceId}\nChat ID Anda: $chatId\n\nMasukkan Chat ID ini ke aplikasi Sukses SMS (Telegram Bot Setup -> Allowed Chat ID) untuk mengaktifkan remote control."
                )
            } else {
                telegramClient.sendMessage(
                    token,
                    chatId,
                    "Akses belum dikonfigurasi. Kirim /id untuk melihat Chat ID Anda lalu masukkan di aplikasi."
                )
            }
            return
        }

        if (chatId !in allowed) {
            logs.log("telegram", "WARN", "Unauthorized Telegram command from chatId=$chatId")
            return
        }

        when (rawCommand) {
            "/start", "/help" -> {
                telegramClient.sendMessage(
                    token,
                    chatId,
                    buildHelpMessage()
                )
            }
            "/id" -> {
                telegramClient.sendMessage(token, chatId, "Chat ID Anda: $chatId")
            }
            "/status" -> {
                val recentCount = messageDao.getRecent().size
                val forwardState = if (settings.telegramForwardIncoming) "Aktif" else "Nonaktif"
                val localState = if (eventBus.localServerRunning.value) "Aktif" else "Mati"
                val reply = buildString {
                    appendLine("📱 Status Gateway")
                    appendLine("Device ID: ${settings.deviceId}")
                    appendLine("Telegram Bot: Aktif")
                    appendLine("Forward SMS Masuk: $forwardState")
                    appendLine("Local Server: $localState")
                    append("Riwayat Pesan Tersimpan: $recentCount")
                }
                telegramClient.sendMessage(token, chatId, reply)
            }
            "/messages", "/inbox" -> {
                val recent = messageDao.getRecent().take(5)
                if (recent.isEmpty()) {
                    telegramClient.sendMessage(token, chatId, "Belum ada pesan.")
                } else {
                    val reply = recent.joinToString("\n\n") { msg ->
                        val preview = msg.text.take(120)
                        "[${msg.state.name}] ${msg.phoneNumber} (${msg.source})\n$preview"
                    }
                    telegramClient.sendMessage(token, chatId, reply)
                }
            }
            "/send", "/sms", "/send1", "/send2" -> {
                if (parts.size < 3 || parts[1].isBlank() || parts[2].isBlank()) {
                    telegramClient.sendMessage(
                        token,
                        chatId,
                        "Format salah.\nGunakan: $rawCommand <nomor_hp> <isi_pesan>\nContoh: /send +628123456789 Halo tes"
                    )
                    return
                }
                val phone = parts[1].trim()
                val body = parts[2].trim()
                val simSlot = when (rawCommand) {
                    "/send1" -> 1
                    "/send2" -> 2
                    else -> null
                }
                val entity = smsService.enqueueMessage(
                    id = null,
                    phoneNumber = phone,
                    text = body,
                    simNumber = simSlot,
                    source = "telegram"
                )
                val simInfo = entity.simNumber?.let { " via SIM $it" } ?: ""
                telegramClient.sendMessage(
                    token,
                    chatId,
                    "⏳ Mengantrekan SMS ke ${entity.phoneNumber}$simInfo\nID: ${entity.id}"
                )
            }
            else -> {
                telegramClient.sendMessage(
                    token,
                    chatId,
                    "Perintah tidak dikenal. Kirim /help untuk melihat daftar perintah."
                )
            }
        }
    }

    private fun buildHelpMessage(): String = buildString {
        appendLine("🤖 Sukses SMS Remote Control")
        appendLine("Device: ${settings.deviceId}")
        appendLine()
        appendLine("Perintah yang tersedia:")
        appendLine("/send <nomor> <pesan> - Kirim SMS (SIM default)")
        appendLine("/send1 <nomor> <pesan> - Kirim SMS via SIM 1")
        appendLine("/send2 <nomor> <pesan> - Kirim SMS via SIM 2")
        appendLine("/messages - Lihat 5 pesan terbaru")
        appendLine("/status - Cek status gateway")
        append("/id - Lihat Chat ID Anda")
    }
}
