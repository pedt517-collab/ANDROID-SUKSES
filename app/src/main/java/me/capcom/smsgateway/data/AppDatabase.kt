package me.capcom.smsgateway.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import me.capcom.smsgateway.data.dao.LogDao
import me.capcom.smsgateway.data.dao.MessageDao
import me.capcom.smsgateway.data.dao.WebhookDao
import me.capcom.smsgateway.data.entities.LogEntryEntity
import me.capcom.smsgateway.data.entities.MessageEntity
import me.capcom.smsgateway.data.entities.ProcessingState
import me.capcom.smsgateway.data.entities.WebhookEntity

class Converters {
    @TypeConverter
    fun fromProcessingState(value: ProcessingState): String = value.name

    @TypeConverter
    fun toProcessingState(value: String): ProcessingState =
        runCatching { ProcessingState.valueOf(value) }.getOrDefault(ProcessingState.Pending)
}

@Database(
    entities = [MessageEntity::class, WebhookEntity::class, LogEntryEntity::class],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun webhookDao(): WebhookDao
    abstract fun logDao(): LogDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "smsgateway.db"
            ).fallbackToDestructiveMigration().build()
    }
}
