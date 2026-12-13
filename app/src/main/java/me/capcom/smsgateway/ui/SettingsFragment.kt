package me.capcom.smsgateway.ui

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat
import me.capcom.smsgateway.R

class SettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)
    }
}
