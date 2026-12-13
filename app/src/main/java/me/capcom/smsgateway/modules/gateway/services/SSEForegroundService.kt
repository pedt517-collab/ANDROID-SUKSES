package me.capcom.smsgateway.modules.gateway.services

import android.app.Service
import android.content.Intent
import android.os.IBinder
import me.capcom.smsgateway.R
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.notifications.NotificationsService
import org.koin.android.ext.android.inject

class SSEForegroundService : Service() {
    private val notifications: NotificationsService by inject()
    private val eventBus: EventBus by inject()
    private val logs: LogsService by inject()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notifications.buildForegroundNotification(
            NotificationsService.CHANNEL_GATEWAY,
            getString(R.string.notification_gateway_title),
            getString(R.string.notification_cloud_text)
        )
        startForeground(NotificationsService.NOTIFICATION_ID_SSE, notification)
        eventBus.setCloudServerRunning(true)
        logs.log("gateway", "INFO", "Cloud SSE service started")
        return START_STICKY
    }

    override fun onDestroy() {
        eventBus.setCloudServerRunning(false)
        logs.log("gateway", "INFO", "Cloud SSE service stopped")
        super.onDestroy()
    }
}
