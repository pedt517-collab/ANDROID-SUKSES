package me.capcom.smsgateway.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "webhooks")
data class WebhookEntity(
    @PrimaryKey
    val id: String,
    val url: String,
    val event: String,
    val createdAt: Long = System.currentTimeMillis()
)
