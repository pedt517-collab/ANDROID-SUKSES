package me.capcom.smsgateway.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey
    val id: String,
    val phoneNumber: String,
    val text: String,
    val state: ProcessingState = ProcessingState.Pending,
    val source: String = "local",
    val type: String = "SMS",
    val simNumber: Int? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
