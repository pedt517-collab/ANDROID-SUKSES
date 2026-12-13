package me.capcom.smsgateway.data.dao

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import me.capcom.smsgateway.data.entities.MessageEntity
import me.capcom.smsgateway.data.entities.ProcessingState

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY createdAt DESC LIMIT 100")
    fun observeRecent(): LiveData<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY createdAt DESC LIMIT 100")
    suspend fun getRecent(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("UPDATE messages SET state = :state, error = :error, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateState(
        id: String,
        state: ProcessingState,
        error: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )
}
