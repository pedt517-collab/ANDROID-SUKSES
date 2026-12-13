package me.capcom.smsgateway.modules.ping.services

import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.capcom.smsgateway.R
import me.capcom.smsgateway.modules.notifications.NotificationsService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.modules.webhooks.WebhookService
import org.koin.android.ext.android.inject

class PingForegroundService : Service() {
    private val notifications: NotificationsService by inject()
    private val settings: SettingsHelper by inject()
    private val webhooks: WebhookService by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notifications.buildForegroundNotification(
            NotificationsService.CHANNEL_PING,
            getString(R.string.notification_gateway_title),
            getString(R.string.notification_ping_text)
        )
        startForeground(NotificationsService.NOTIFICATION_ID_PING, notification)

        scope.launch {
            val interval = settings.pingIntervalSeconds.coerceAtLeast(15)
            while (isActive) {
                webhooks.emit("system:ping", mapOf("timestamp" to System.currentTimeMillis()))
                delay(interval * 1000L)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
