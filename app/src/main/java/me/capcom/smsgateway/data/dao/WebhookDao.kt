package me.capcom.smsgateway.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import me.capcom.smsgateway.data.entities.WebhookEntity

@Dao
interface WebhookDao {
    @Query("SELECT * FROM webhooks ORDER BY createdAt DESC")
    suspend fun getAll(): List<WebhookEntity>

    @Query("SELECT * FROM webhooks WHERE event = :event")
    suspend fun getByEvent(event: String): List<WebhookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(webhook: WebhookEntity)

    @Query("DELETE FROM webhooks WHERE id = :id")
    suspend fun deleteById(id: String): Int
}
