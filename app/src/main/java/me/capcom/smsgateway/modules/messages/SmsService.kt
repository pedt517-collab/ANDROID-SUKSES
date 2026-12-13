package me.capcom.smsgateway.modules.messages

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.aventrix.jnanoid.jnanoid.NanoIdUtils
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.capcom.smsgateway.data.dao.MessageDao
import me.capcom.smsgateway.data.entities.MessageEntity
import me.capcom.smsgateway.data.entities.ProcessingState
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.events.GatewayEvent
import me.capcom.smsgateway.modules.firebase.FirestoreSyncRepository
import me.capcom.smsgateway.modules.logs.LogsService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.modules.webhooks.WebhookService
import me.capcom.smsgateway.receivers.EventsReceiver

class SmsService(
    private val context: Context,
    private val messageDao: MessageDao,
    private val settings: SettingsHelper,
    private val eventBus: EventBus,
    private val webhooks: WebhookService,
    private val logs: LogsService,
    private val firestoreSync: FirestoreSyncRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val phoneUtil = PhoneNumberUtil.getInstance()

    fun normalizePhone(raw: String): String {
        val trimmed = raw.trim()
        return runCatching {
            val parsed = phoneUtil.parse(trimmed, "US")
            if (phoneUtil.isValidNumber(parsed)) {
                phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            } else {
                trimmed
            }
        }.getOrDefault(trimmed)
    }

    suspend fun enqueueMessage(
        id: String?,
        phoneNumber: String,
        text: String,
        simNumber: Int? = null,
        source: String = "local"
    ): MessageEntity {
        val messageId = id?.takeIf { it.isNotBlank() } ?: "msg_${NanoIdUtils.randomNanoId()}"
        val normalized = normalizePhone(phoneNumber)
        val entity = MessageEntity(
            id = messageId,
            phoneNumber = normalized,
            text = text,
            state = ProcessingState.Pending,
            source = source,
            type = "SMS",
            simNumber = simNumber ?: settings.defaultSimSlot
        )
        messageDao.insert(entity)
        if (firestoreSync.currentUserIdOrNull() != null) {
            scope.launch { firestoreSync.upsertMessage(entity) }
        }
        scope.launch { dispatchSms(entity) }
        return entity
    }

    suspend fun cancelMessage(id: String): MessageEntity? {
        val existing = messageDao.getById(id) ?: return null
        if (existing.state == ProcessingState.Pending) {
            messageDao.updateState(id, ProcessingState.Cancelled)
            if (firestoreSync.currentUserIdOrNull() != null) {
                firestoreSync.updateMessageState(id, ProcessingState.Cancelled)
            }
            eventBus.emit(GatewayEvent.MessageStateChanged(id, ProcessingState.Cancelled.name))
            webhooks.emit("sms:cancelled", mapOf("messageId" to id))
            return messageDao.getById(id)
        }
        return existing
    }

    private suspend fun dispatchSms(entity: MessageEntity) {
        try {
            val smsManager = resolveSmsManager(entity.simNumber)
            val parts = smsManager.divideMessage(entity.text)
            val flags = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0) or
                PendingIntent.FLAG_UPDATE_CURRENT

            val sentIntents = ArrayList<PendingIntent>(parts.size)
            val deliveryIntents = if (settings.deliveryReport) ArrayList<PendingIntent>(parts.size) else null

            for (i in parts.indices) {
                val sentIntent = Intent(EventsReceiver.ACTION_SENT).apply {
                    `package` = context.packageName
                    putExtra(EventsReceiver.EXTRA_MESSAGE_ID, entity.id)
                    putExtra(EventsReceiver.EXTRA_PART_INDEX, i)
                }
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        (entity.id.hashCode() * 31) + i,
                        sentIntent,
                        flags
                    )
                )

                if (deliveryIntents != null) {
                    val deliveredIntent = Intent(EventsReceiver.ACTION_DELIVERED).apply {
                        `package` = context.packageName
                        putExtra(EventsReceiver.EXTRA_MESSAGE_ID, entity.id)
                        putExtra(EventsReceiver.EXTRA_PART_INDEX, i)
                    }
                    deliveryIntents.add(
                        PendingIntent.getBroadcast(
                            context,
                            (entity.id.hashCode() * 31) + i + 10000,
                            deliveredIntent,
                            flags
                        )
                    )
                }
            }

            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(
                    entity.phoneNumber,
                    null,
                    parts,
                    sentIntents,
                    deliveryIntents
                )
            } else {
                smsManager.sendTextMessage(
                    entity.phoneNumber,
                    null,
                    entity.text,
                    sentIntents.firstOrNull(),
                    deliveryIntents?.firstOrNull()
                )
            }
            messageDao.updateState(entity.id, ProcessingState.Processed)
            if (firestoreSync.currentUserIdOrNull() != null) {
                firestoreSync.updateMessageState(entity.id, ProcessingState.Processed)
            }
            logs.log("messages", "INFO", "Dispatched SMS ${entity.id} to ${entity.phoneNumber}")
        } catch (t: Throwable) {
            logs.log("messages", "ERROR", "Failed to send SMS ${entity.id}: ${t.message}")
            val errMsg = t.message ?: "Send failed"
            messageDao.updateState(entity.id, ProcessingState.Failed, errMsg)
            if (firestoreSync.currentUserIdOrNull() != null) {
                firestoreSync.updateMessageState(entity.id, ProcessingState.Failed, errMsg)
            }
            eventBus.emit(GatewayEvent.MessageStateChanged(entity.id, ProcessingState.Failed.name))
            webhooks.emit(
                "sms:failed",
                mapOf(
                    "messageId" to entity.id,
                    "phoneNumber" to entity.phoneNumber,
                    "reason" to (t.message ?: "Send failed")
                )
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveSmsManager(simNumber: Int?): SmsManager {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1 && simNumber != null) {
            val subManager = ContextCompat.getSystemService(context, SubscriptionManager::class.java)
            val subInfo = runCatching {
                subManager?.activeSubscriptionInfoList?.firstOrNull { it.simSlotIndex == simNumber - 1 }
            }.getOrNull()
            if (subInfo != null) {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                        .createForSubscriptionId(subInfo.subscriptionId)
                } else {
                    SmsManager.getSmsManagerForSubscriptionId(subInfo.subscriptionId)
                }
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        }
    }

    suspend fun handleIncomingSms(sender: String, body: String, simNumber: Int?) {
        val id = "in_${NanoIdUtils.randomNanoId()}"
        val entity = MessageEntity(
            id = id,
            phoneNumber = sender,
            text = body,
            state = ProcessingState.Delivered,
            source = "inbox",
            type = "SMS",
            simNumber = simNumber
        )
        messageDao.insert(entity)
        if (firestoreSync.currentUserIdOrNull() != null) {
            firestoreSync.upsertMessage(entity)
        }
        eventBus.emit(GatewayEvent.SmsReceived(sender, body, simNumber))
        webhooks.emit(
            "sms:received",
            mapOf(
                "messageId" to id,
                "sender" to sender,
                "message" to body,
                "simNumber" to simNumber
            )
        )
    }
}
