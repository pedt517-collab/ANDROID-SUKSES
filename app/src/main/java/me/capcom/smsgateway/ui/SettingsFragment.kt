package me.capcom.smsgateway.ui

import android.os.Bundle
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import me.capcom.smsgateway.R
import me.capcom.smsgateway.modules.settings.SettingsHelper
import org.koin.android.ext.android.inject

class SettingsFragment : PreferenceFragmentCompat() {
    private val settings: SettingsHelper by inject()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<EditTextPreference>("telegram.bot_token")?.summaryProvider =
            Preference.SummaryProvider<EditTextPreference> { pref ->
                val token = pref.text?.trim()?.takeIf { it.isNotEmpty() } ?: settings.telegramBotToken
                if (token.isEmpty()) {
                    "Not configured"
                } else {
                    "Configured (••••${token.takeLast(4)})"
                }
            }

        findPreference<EditTextPreference>("telegram.chat_id")?.summaryProvider =
            Preference.SummaryProvider<EditTextPreference> { pref ->
                val chatId = pref.text?.trim()?.takeIf { it.isNotEmpty() } ?: settings.telegramChatId
                chatId.ifEmpty { getString(R.string.settings_telegram_chat_id_summary) }
            }
    }
}
