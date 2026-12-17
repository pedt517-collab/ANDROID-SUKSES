package me.capcom.smsgateway.modules.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.aventrix.jnanoid.jnanoid.NanoIdUtils
import me.capcom.smsgateway.BuildConfig

class SettingsHelper(context: Context) {
    private val prefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    init {
        if (!prefs.contains("telegram.enabled") && BuildConfig.TELEGRAM_BOT_TOKEN.isNotBlank()) {
            prefs.edit().putBoolean("telegram.enabled", true).apply()
        }
    }

    var deviceId: String
        get() {
            var id = prefs.getString("device.id", null)
            if (id.isNullOrBlank()) {
                id = NanoIdUtils.randomNanoId()
                prefs.edit().putString("device.id", id).apply()
            }
            return id
        }
        set(value) {
            prefs.edit().putString("device.id", value).apply()
        }

    var autostart: Boolean
        get() = prefs.getBoolean("general.autostart", false)
        set(value) = prefs.edit().putBoolean("general.autostart", value).apply()

    var localServerEnabled: Boolean
        get() = prefs.getBoolean("local_server.enabled", true)
        set(value) = prefs.edit().putBoolean("local_server.enabled", value).apply()

    var localServerPort: Int
        get() = prefs.getString("local_server.port", "8080")?.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
        set(value) = prefs.edit().putString("local_server.port", value.toString()).apply()

    var localServerUsername: String
        get() {
            var user = prefs.getString("local_server.username", null)
            if (user.isNullOrBlank()) {
                user = "sms"
                prefs.edit().putString("local_server.username", user).apply()
            }
            return user
        }
        set(value) = prefs.edit().putString("local_server.username", value).apply()

    var localServerPassword: String
        get() {
            var pass = prefs.getString("local_server.password", null)
            if (pass.isNullOrBlank()) {
                pass = NanoIdUtils.randomNanoId(
                    NanoIdUtils.DEFAULT_NUMBER_GENERATOR,
                    "abcdefghijkmnpqrstuvwxyz23456789".toCharArray(),
                    8
                )
                prefs.edit().putString("local_server.password", pass).apply()
            }
            return pass
        }
        set(value) = prefs.edit().putString("local_server.password", value).apply()

    var cloudServerEnabled: Boolean
        get() = prefs.getBoolean("cloud_server.enabled", false)
        set(value) = prefs.edit().putBoolean("cloud_server.enabled", value).apply()

    var cloudApiUrl: String
        get() = prefs.getString("cloud_server.api_url", "https://api.sms-gate.app/3rdparty/v1")
            ?: "https://api.sms-gate.app/3rdparty/v1"
        set(value) = prefs.edit().putString("cloud_server.api_url", value).apply()

    var deliveryReport: Boolean
        get() = prefs.getBoolean("messages.delivery_report", true)
        set(value) = prefs.edit().putBoolean("messages.delivery_report", value).apply()

    var defaultSimSlot: Int
        get() = prefs.getString("messages.sim_slot", "1")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        set(value) = prefs.edit().putString("messages.sim_slot", value.toString()).apply()

    var pingIntervalSeconds: Int
        get() = prefs.getString("ping.interval_seconds", "0")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        set(value) = prefs.edit().putString("ping.interval_seconds", value.toString()).apply()

    var fcmToken: String?
        get() = prefs.getString("cloud_server.fcm_token", null)
        set(value) = prefs.edit().putString("cloud_server.fcm_token", value).apply()

    var telegramEnabled: Boolean
        get() = prefs.getBoolean("telegram.enabled", BuildConfig.TELEGRAM_BOT_TOKEN.isNotBlank())
        set(value) = prefs.edit().putBoolean("telegram.enabled", value).apply()

    var telegramBotToken: String
        get() = prefs.getString("telegram.bot_token", null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: BuildConfig.TELEGRAM_BOT_TOKEN.trim()
        set(value) = prefs.edit().putString("telegram.bot_token", value.trim()).apply()

    var telegramChatId: String
        get() = prefs.getString("telegram.chat_id", null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: BuildConfig.TELEGRAM_CHAT_ID.trim()
        set(value) = prefs.edit().putString("telegram.chat_id", value.trim()).apply()

    var telegramForwardIncoming: Boolean
        get() = prefs.getBoolean("telegram.forward_incoming", true)
        set(value) = prefs.edit().putBoolean("telegram.forward_incoming", value).apply()

    var telegramLastUpdateId: Long
        get() = prefs.getLong("telegram.last_update_id", 0L)
        set(value) = prefs.edit().putLong("telegram.last_update_id", value).apply()

    fun allowedTelegramChatIds(): Set<Long> =
        telegramChatId.split(",", ";", " ", "\n")
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()
}
