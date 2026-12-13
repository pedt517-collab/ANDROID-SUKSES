package me.capcom.smsgateway.modules.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.webhooks.WebhookService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class MmsReceiver : BroadcastReceiver(), KoinComponent {
    private val logs: LogsService by inject()
    private val webhooks: WebhookService by inject()

    override fun onReceive(context: Context, intent: Intent) {
        logs.log("receiver", "INFO", "MMS WAP push received: ${intent.action}")
        webhooks.emit("mms:received", mapOf("receivedAt" to System.currentTimeMillis()))
    }
}
