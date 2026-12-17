package me.capcom.smsgateway.modules.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import me.capcom.smsgateway.MainActivity
import me.capcom.smsgateway.R

class NotificationsService(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val gatewayChannel = NotificationChannel(
                CHANNEL_GATEWAY,
                context.getString(R.string.notification_channel_gateway),
                NotificationManager.IMPORTANCE_LOW
            )
            val pingChannel = NotificationChannel(
                CHANNEL_PING,
                context.getString(R.string.notification_channel_ping),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(gatewayChannel)
            manager.createNotificationChannel(pingChannel)
        }
    }

    fun buildForegroundNotification(channelId: String, title: String, content: String): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, flags)

        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_messages)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val CHANNEL_GATEWAY = "sms_gateway_service"
        const val CHANNEL_PING = "sms_gateway_ping"
        const val NOTIFICATION_ID_WEB = 1001
        const val NOTIFICATION_ID_SSE = 1002
        const val NOTIFICATION_ID_PING = 1003
        const val NOTIFICATION_ID_TELEGRAM = 1004
    }
}
