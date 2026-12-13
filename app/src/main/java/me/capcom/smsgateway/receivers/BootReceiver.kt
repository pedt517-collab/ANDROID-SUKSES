package me.capcom.smsgateway.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.capcom.smsgateway.modules.orchestrator.OrchestratorService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class BootReceiver : BroadcastReceiver(), KoinComponent {
    private val settings: SettingsHelper by inject()
    private val orchestrator: OrchestratorService by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (settings.autostart) {
            runCatching { orchestrator.start() }
        }
    }
}
