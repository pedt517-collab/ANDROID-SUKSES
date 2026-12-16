package me.capcom.smsgateway.modules.firebase

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import me.capcom.smsgateway.R
import me.capcom.smsgateway.data.entities.MessageEntity
import me.capcom.smsgateway.data.entities.ProcessingState
import me.capcom.smsgateway.data.entities.WebhookEntity

class FirestoreSyncRepository(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth? = null
) {
    constructor(context: Context) : this(
        if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        } else {
            null
        },
        if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
            Firebase.auth
        } else {
            null
        }
    )

    private fun requireUserId(): String {
        val uid = auth?.currentUser?.uid
        require(!uid.isNullOrBlank()) { "User must be signed in with Google before accessing Firestore." }
        return uid
    }

    fun currentUserIdOrNull(): String? = auth?.currentUser?.uid?.takeIf { it.isNotBlank() }

    suspend fun ensureUserProfile(deviceId: String): Result<Unit> {
        val firestore = db ?: return Result.success(Unit)
        val firebaseAuth = auth ?: return Result.success(Unit)
        var docPath = "users/unauthenticated"
        return try {
            val user = firebaseAuth.currentUser ?: error("User must be signed in with Google before accessing Firestore.")
            val uid = user.uid
            require(uid.isNotBlank()) { "Blank UID" }
            val docRef = firestore.collection("users").document(uid)
            docPath = docRef.path
            val snapshot = docRef.get().await()
            val commonFields = mapOf<String, Any?>(
                "displayName" to user.displayName?.take(120),
                "email" to user.email?.take(254),
                "deviceId" to deviceId.take(64),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            if (!snapshot.exists()) {
                val createPayload = commonFields.toMutableMap().apply {
                    put("userId", uid)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            } else {
                docRef.update(commonFields).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeMessages(userId: String): Flow<List<SyncedMessage>> {
        val firestore = db ?: return flowOf(emptyList())
        val firebaseAuth = auth ?: return flowOf(emptyList())
        return flow {
            require(userId.isNotBlank()) { "userId must not be blank" }
            val path = "users/$userId/messages"
            emitAll(
                firestore.collection("users").document(userId).collection("messages")
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            SyncedMessage::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && firebaseAuth.currentUser?.uid == userId) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun upsertMessage(entity: MessageEntity): Result<Unit> {
        val firestore = db ?: return Result.success(Unit)
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/messages/${entity.id}"
        return try {
            val uid = requireUserId()
            require(entity.id.isNotBlank()) { "Message ID must not be blank" }
            require(entity.phoneNumber.isNotBlank() && entity.phoneNumber.length <= 64) { "Invalid phoneNumber" }
            require(entity.text.isNotBlank() && entity.text.length <= 4000) { "Invalid text length" }

            val docRef = firestore.collection("users").document(uid)
                .collection("messages").document(entity.id)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "phoneNumber" to entity.phoneNumber.take(64),
                    "text" to entity.text.take(4000),
                    "state" to entity.state.name,
                    "source" to entity.source.take(32).ifBlank { "local" },
                    "type" to entity.type.take(16).ifBlank { "SMS" },
                    "simNumber" to entity.simNumber?.takeIf { it in 1..8 }?.toLong(),
                    "error" to entity.error?.take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
                Result.success(Unit)
            } else {
                val existingState = existing.getString("state")
                if (existingState in listOf("Pending", "Processed", "Sent")) {
                    updateMessageState(entity.id, entity.state, entity.error)
                } else {
                    Result.success(Unit)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMessageState(
        messageId: String,
        state: ProcessingState,
        error: String? = null
    ): Result<Unit> {
        val firestore = db ?: return Result.success(Unit)
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/messages/$messageId"
        return try {
            val uid = requireUserId()
            require(messageId.isNotBlank()) { "Message ID must not be blank" }
            val docRef = firestore.collection("users").document(uid)
                .collection("messages").document(messageId)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (!existing.exists()) return Result.success(Unit)
            val existingState = existing.getString("state")
            if (existingState !in listOf("Pending", "Processed", "Sent")) {
                return Result.success(Unit)
            }

            val updates = mapOf<String, Any?>(
                "state" to state.name,
                "error" to error?.take(500),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertWebhook(entity: WebhookEntity): Result<Unit> {
        val firestore = db ?: return Result.success(Unit)
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/webhooks/${entity.id}"
        return try {
            val uid = requireUserId()
            require(entity.id.isNotBlank()) { "Webhook ID must not be blank" }
            require(entity.url.isNotBlank() && entity.url.length <= 500) { "Invalid webhook URL" }
            require(entity.event.isNotBlank() && entity.event.length <= 64) { "Invalid webhook event" }

            val docRef = firestore.collection("users").document(uid)
                .collection("webhooks").document(entity.id)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf<String, Any>(
                    "userId" to uid,
                    "url" to entity.url.take(500),
                    "event" to entity.event.take(64),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "url" to entity.url.take(500),
                        "event" to entity.event.take(64),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteWebhook(webhookId: String): Result<Unit> {
        val firestore = db ?: return Result.success(Unit)
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/webhooks/$webhookId"
        return try {
            val uid = requireUserId()
            require(webhookId.isNotBlank()) { "Webhook ID must not be blank" }
            val docRef = firestore.collection("users").document(uid)
                .collection("webhooks").document(webhookId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
