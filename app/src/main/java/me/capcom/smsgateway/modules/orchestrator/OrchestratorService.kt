package me.capcom.smsgateway.modules.orchestrator

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import me.capcom.smsgateway.modules.gateway.services.SSEForegroundService
import me.capcom.smsgateway.modules.localserver.WebService
import me.capcom.smsgateway.modules.ping.services.PingForegroundService
import me.capcom.smsgateway.modules.receiver.MessagesReceiver
import me.capcom.smsgateway.modules.receiver.MmsReceiver
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.modules.telegram.TelegramForegroundService
import me.capcom.smsgateway.modules.webhooks.WebhookService

class OrchestratorService(
    private val context: Context,
    private val settings: SettingsHelper,
    private val webhooks: WebhookService
) {
    fun start() {
        if (settings.localServerEnabled) {
            ContextCompat.startForegroundService(context, Intent(context, WebService::class.java))
        }
        if (settings.cloudServerEnabled) {
            ContextCompat.startForegroundService(context, Intent(context, SSEForegroundService::class.java))
        }
        if (settings.telegramEnabled && settings.telegramBotToken.isNotBlank()) {
            ContextCompat.startForegroundService(context, Intent(context, TelegramForegroundService::class.java))
        }
        if (settings.pingIntervalSeconds > 0) {
            ContextCompat.startForegroundService(context, Intent(context, PingForegroundService::class.java))
        }
        setReceiversEnabled(true)
        webhooks.emit("app:started", mapOf("deviceId" to settings.deviceId))
    }

    fun stop() {
        context.stopService(Intent(context, WebService::class.java))
        context.stopService(Intent(context, SSEForegroundService::class.java))
        context.stopService(Intent(context, TelegramForegroundService::class.java))
        context.stopService(Intent(context, PingForegroundService::class.java))
        setReceiversEnabled(false)
    }

    private fun setReceiversEnabled(enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        listOf(MessagesReceiver::class.java, MmsReceiver::class.java).forEach { cls ->
            runCatching {
                context.packageManager.setComponentEnabledSetting(
                    ComponentName(context, cls),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
