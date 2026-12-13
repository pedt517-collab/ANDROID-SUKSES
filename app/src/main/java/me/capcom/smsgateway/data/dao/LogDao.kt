package me.capcom.smsgateway.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import me.capcom.smsgateway.data.entities.LogEntryEntity

@Dao
interface LogDao {
    @Query("SELECT * FROM logs ORDER BY createdAt DESC LIMIT 200")
    suspend fun getRecent(): List<LogEntryEntity>

    @Insert
    suspend fun insert(entry: LogEntryEntity)

    @Query("DELETE FROM logs WHERE createdAt < :before")
    suspend fun deleteOlderThan(before: Long)
}
