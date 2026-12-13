package me.capcom.smsgateway.modules.logs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.capcom.smsgateway.data.dao.LogDao
import me.capcom.smsgateway.data.entities.LogEntryEntity

class LogsService(private val logDao: LogDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun log(module: String, priority: String, message: String) {
        scope.launch {
            runCatching {
                logDao.insert(
                    LogEntryEntity(
                        module = module,
                        priority = priority,
                        message = message
                    )
                )
            }
        }
    }

    suspend fun getRecent(): List<LogEntryEntity> = logDao.getRecent()
}
