package me.capcom.smsgateway.receivers

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.capcom.smsgateway.data.dao.MessageDao
import me.capcom.smsgateway.data.entities.ProcessingState
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.events.GatewayEvent
import me.capcom.smsgateway.modules.firebase.FirestoreSyncRepository
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.webhooks.WebhookService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class EventsReceiver : BroadcastReceiver(), KoinComponent {
    private val messageDao: MessageDao by inject()
    private val eventBus: EventBus by inject()
    private val webhooks: WebhookService by inject()
    private val logs: LogsService by inject()
    private val firestoreSync: FirestoreSyncRepository by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID) ?: return
        val action = intent.action ?: return
        val result = resultCode
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_SENT, ACTION_MMS_SENT -> {
                        if (result == Activity.RESULT_OK) {
                            messageDao.updateState(messageId, ProcessingState.Sent)
                            if (firestoreSync.currentUserIdOrNull() != null) {
                                firestoreSync.updateMessageState(messageId, ProcessingState.Sent)
                            }
                            eventBus.emit(GatewayEvent.MessageStateChanged(messageId, ProcessingState.Sent.name))
                            webhooks.emit("sms:sent", mapOf("messageId" to messageId))
                        } else {
                            val err = "Send failed (code=$result)"
                            messageDao.updateState(messageId, ProcessingState.Failed, err)
                            if (firestoreSync.currentUserIdOrNull() != null) {
                                firestoreSync.updateMessageState(messageId, ProcessingState.Failed, err)
                            }
                            eventBus.emit(GatewayEvent.MessageStateChanged(messageId, ProcessingState.Failed.name))
                            webhooks.emit("sms:failed", mapOf("messageId" to messageId, "reason" to err))
                        }
                    }
                    ACTION_DELIVERED -> {
                        if (result == Activity.RESULT_OK) {
                            messageDao.updateState(messageId, ProcessingState.Delivered)
                            if (firestoreSync.currentUserIdOrNull() != null) {
                                firestoreSync.updateMessageState(messageId, ProcessingState.Delivered)
                            }
                            eventBus.emit(GatewayEvent.MessageStateChanged(messageId, ProcessingState.Delivered.name))
                            webhooks.emit("sms:delivered", mapOf("messageId" to messageId))
                        }
                    }
                }
            } catch (t: Throwable) {
                logs.log("events", "WARN", "Malformed event for $messageId: ${t.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SENT = "me.capcom.smsgateway.ACTION_SENT"
        const val ACTION_DELIVERED = "me.capcom.smsgateway.ACTION_DELIVERED"
        const val ACTION_MMS_SENT = "me.capcom.smsgateway.ACTION_MMS_SENT"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_PART_INDEX = "part_index"
    }
}
