package me.capcom.smsgateway.modules.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.capcom.smsgateway.modules.messages.SmsService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class MessagesReceiver : BroadcastReceiver(), KoinComponent {
    private val smsService: SmsService by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION &&
            intent.action != Telephony.Sms.Intents.DATA_SMS_RECEIVED_ACTION
        ) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val sender = messages.firstOrNull()?.displayOriginatingAddress ?: "Unknown"
        val body = messages.joinToString(separator = "") { it.displayMessageBody ?: "" }
        val slot = intent.getIntExtra("slot", -1).takeIf { it >= 0 }?.plus(1)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                smsService.handleIncomingSms(sender, body, slot)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
