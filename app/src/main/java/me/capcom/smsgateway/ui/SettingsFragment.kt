package me.capcom.smsgateway.ui

import android.os.Bundle
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import me.capcom.smsgateway.R

class SettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<EditTextPreference>("telegram.bot_token")?.summaryProvider =
            Preference.SummaryProvider<EditTextPreference> { pref ->
                val token = pref.text?.trim().orEmpty()
                if (token.isEmpty()) {
                    "Not configured"
                } else {
                    "Configured (••••${token.takeLast(4)})"
                }
            }
    }
}
