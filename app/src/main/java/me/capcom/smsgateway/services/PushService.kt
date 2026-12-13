package me.capcom.smsgateway.services

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class PushService : FirebaseMessagingService(), KoinComponent {
    private val settings: SettingsHelper by inject()
    private val logs: LogsService by inject()

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        settings.fcmToken = token
        logs.log("push", "INFO", "FCM token refreshed")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (!settings.cloudServerEnabled) return
        logs.log("push", "INFO", "FCM message received: ${message.data["event"] ?: "unknown"}")
    }
}
