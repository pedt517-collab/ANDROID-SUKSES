package me.capcom.smsgateway.modules.events

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface GatewayEvent {
    data class ServiceStateChanged(val running: Boolean) : GatewayEvent
    data class MessageStateChanged(val messageId: String, val state: String) : GatewayEvent
    data class SmsReceived(val sender: String, val body: String, val simNumber: Int?) : GatewayEvent
}

class EventBus {
    private val _events = MutableSharedFlow<GatewayEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<GatewayEvent> = _events.asSharedFlow()

    private val _localServerRunning = MutableStateFlow(false)
    val localServerRunning: StateFlow<Boolean> = _localServerRunning.asStateFlow()

    private val _cloudServerRunning = MutableStateFlow(false)
    val cloudServerRunning: StateFlow<Boolean> = _cloudServerRunning.asStateFlow()

    private val _telegramBotRunning = MutableStateFlow(false)
    val telegramBotRunning: StateFlow<Boolean> = _telegramBotRunning.asStateFlow()

    fun setLocalServerRunning(running: Boolean) {
        _localServerRunning.value = running
        _events.tryEmit(
            GatewayEvent.ServiceStateChanged(
                running || _cloudServerRunning.value || _telegramBotRunning.value
            )
        )
    }

    fun setCloudServerRunning(running: Boolean) {
        _cloudServerRunning.value = running
        _events.tryEmit(
            GatewayEvent.ServiceStateChanged(
                running || _localServerRunning.value || _telegramBotRunning.value
            )
        )
    }

    fun setTelegramBotRunning(running: Boolean) {
        _telegramBotRunning.value = running
        _events.tryEmit(
            GatewayEvent.ServiceStateChanged(
                running || _localServerRunning.value || _cloudServerRunning.value
            )
        )
    }

    fun emit(event: GatewayEvent) {
        _events.tryEmit(event)
    }
}
