package me.capcom.smsgateway.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import me.capcom.smsgateway.R
import me.capcom.smsgateway.databinding.DialogSendSmsBinding
import me.capcom.smsgateway.databinding.DialogTelegramConfigBinding
import me.capcom.smsgateway.databinding.FragmentHomeBinding
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.localserver.WebService
import me.capcom.smsgateway.modules.messages.SmsService
import me.capcom.smsgateway.modules.orchestrator.OrchestratorService
import me.capcom.smsgateway.modules.settings.SettingsHelper
import me.capcom.smsgateway.modules.telegram.TelegramForegroundService
import org.koin.android.ext.android.inject

class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val settings: SettingsHelper by inject()
    private val eventBus: EventBus by inject()
    private val orchestrator: OrchestratorService by inject()
    private val smsService: SmsService by inject()

    private var isUpdatingSwitches = false

    private val requiredPermissions = arrayOf(
        Manifest.permission.SEND_SMS,
        Manifest.permission.RECEIVE_SMS,
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_PHONE_STATE
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updatePermissionBanner()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.buttonGrantPermissions.setOnClickListener {
            permissionLauncher.launch(requiredPermissions)
        }

        binding.buttonToggleGateway.setOnClickListener {
            if (isAnyServiceRunning()) {
                orchestrator.stop()
            } else {
                orchestrator.start()
            }
        }

        binding.buttonSendTest.setOnClickListener {
            showSendDialog()
        }

        binding.switchTelegramBot.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingSwitches) return@setOnCheckedChangeListener
            if (isChecked && settings.telegramBotToken.isBlank()) {
                isUpdatingSwitches = true
                binding.switchTelegramBot.isChecked = false
                isUpdatingSwitches = false
                showTelegramConfigDialog(enableAfterSave = true)
                return@setOnCheckedChangeListener
            }
            settings.telegramEnabled = isChecked
            if (isChecked && settings.telegramBotToken.isNotBlank()) {
                ContextCompat.startForegroundService(
                    requireContext(),
                    Intent(requireContext(), TelegramForegroundService::class.java)
                )
            } else if (!isChecked) {
                requireContext().stopService(
                    Intent(requireContext(), TelegramForegroundService::class.java)
                )
            }
            refreshUi()
        }

        binding.buttonConfigureTelegram.setOnClickListener {
            showTelegramConfigDialog(enableAfterSave = true)
        }

        binding.switchLocalServer.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingSwitches) return@setOnCheckedChangeListener
            settings.localServerEnabled = isChecked
        }

        binding.switchCloudServer.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingSwitches) return@setOnCheckedChangeListener
            settings.cloudServerEnabled = isChecked
            refreshUi()
        }

        binding.buttonCopyEndpoint.setOnClickListener {
            copyText("Endpoint", binding.textLocalEndpoint.text.toString())
        }
        binding.buttonCopyUsername.setOnClickListener {
            copyText("Username", binding.textUsername.text.toString())
        }
        binding.buttonCopyPassword.setOnClickListener {
            copyText("Password", binding.textPassword.text.toString())
        }

        binding.buttonOpenDocs.setOnClickListener {
            val url = "http://127.0.0.1:${settings.localServerPort}/docs"
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }.onFailure {
                Toast.makeText(requireContext(), url, Toast.LENGTH_SHORT).show()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                eventBus.localServerRunning,
                eventBus.cloudServerRunning,
                eventBus.telegramBotRunning
            ) { local, cloud, telegram ->
                local || cloud || telegram
            }.collect { running ->
                updateRunningState(running)
                updateTelegramStatusText()
            }
        }

        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
        updatePermissionBanner()
    }

    private fun isAnyServiceRunning(): Boolean =
        eventBus.localServerRunning.value ||
            eventBus.cloudServerRunning.value ||
            eventBus.telegramBotRunning.value

    private fun refreshUi() {
        val ip = WebService.getLocalIpAddress() ?: "127.0.0.1"
        val port = settings.localServerPort
        binding.textDeviceIdBadge.text = settings.deviceId
        binding.textLocalEndpoint.text = "http://$ip:$port"
        binding.textUsername.text = settings.localServerUsername
        binding.textPassword.text = settings.localServerPassword

        isUpdatingSwitches = true
        binding.switchTelegramBot.isChecked = settings.telegramEnabled
        binding.switchLocalServer.isChecked = settings.localServerEnabled
        binding.switchCloudServer.isChecked = settings.cloudServerEnabled
        isUpdatingSwitches = false

        val userEmail = if (com.google.firebase.FirebaseApp.getApps(requireContext()).isNotEmpty()) {
            com.google.firebase.Firebase.auth.currentUser?.email
        } else {
            null
        }
        val cloudBase = if (settings.cloudServerEnabled) {
            "${getString(R.string.enabled)} (${settings.cloudApiUrl})"
        } else {
            getString(R.string.disabled)
        }
        binding.textCloudStatus.text = if (!userEmail.isNullOrBlank()) {
            "$cloudBase · ${getString(R.string.signed_in_as, userEmail)}"
        } else {
            cloudBase
        }
        updateTelegramStatusText()
        updateRunningState(isAnyServiceRunning())
    }

    private fun updateTelegramStatusText() {
        if (_binding == null) return
        val token = settings.telegramBotToken
        val chatId = settings.telegramChatId
        val runningSuffix = if (eventBus.telegramBotRunning.value) " (${getString(R.string.enabled)})" else ""
        binding.textTelegramStatus.text = when {
            token.isBlank() -> getString(R.string.telegram_not_configured)
            chatId.isBlank() -> "${getString(R.string.telegram_chat_id_pending)}$runningSuffix"
            else -> "${getString(R.string.telegram_configured_summary, chatId)}$runningSuffix"
        }
    }

    private fun updateRunningState(running: Boolean) {
        if (_binding == null) return
        if (running) {
            binding.textGatewayStatus.setText(R.string.gateway_status_running)
            binding.textGatewayStatus.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.success)
            )
            binding.buttonToggleGateway.setText(R.string.stop_service)
            binding.buttonToggleGateway.setIconResource(R.drawable.ic_stop)
        } else {
            binding.textGatewayStatus.setText(R.string.gateway_status_stopped)
            binding.textGatewayStatus.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.on_surface)
            )
            binding.buttonToggleGateway.setText(R.string.start_service)
            binding.buttonToggleGateway.setIconResource(R.drawable.ic_play)
        }
    }

    private fun updatePermissionBanner() {
        val allGranted = requiredPermissions.all {
            ContextCompat.checkSelfPermission(requireContext(), it) == PackageManager.PERMISSION_GRANTED
        }
        binding.cardPermissions.visibility = if (allGranted) View.GONE else View.VISIBLE
    }

    private fun showTelegramConfigDialog(enableAfterSave: Boolean) {
        val dialogBinding = DialogTelegramConfigBinding.inflate(layoutInflater)
        dialogBinding.editTelegramToken.setText(settings.telegramBotToken)
        dialogBinding.editTelegramChatId.setText(settings.telegramChatId)
        dialogBinding.switchTelegramForward.isChecked = settings.telegramForwardIncoming

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.telegram_dialog_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.telegram_save) { _, _ ->
                val token = dialogBinding.editTelegramToken.text?.toString()?.trim().orEmpty()
                val chatId = dialogBinding.editTelegramChatId.text?.toString()?.trim().orEmpty()
                val forward = dialogBinding.switchTelegramForward.isChecked

                if (token.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.telegram_token_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                settings.telegramBotToken = token
                settings.telegramChatId = chatId
                settings.telegramForwardIncoming = forward
                if (enableAfterSave) {
                    settings.telegramEnabled = true
                }

                if (settings.telegramEnabled) {
                    val intent = Intent(requireContext(), TelegramForegroundService::class.java)
                    requireContext().stopService(intent)
                    orchestrator.start()
                }

                Toast.makeText(requireContext(), R.string.telegram_saved, Toast.LENGTH_SHORT).show()
                refreshUi()
            }
            .show()
    }

    private fun showSendDialog() {
        val dialogBinding = DialogSendSmsBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_send_sms_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_send) { _, _ ->
                val phone = dialogBinding.editPhoneNumber.text?.toString()?.trim().orEmpty()
                val text = dialogBinding.editMessageText.text?.toString()?.trim().orEmpty()
                if (phone.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.error_invalid_phone, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (text.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.error_empty_message, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    smsService.enqueueMessage(null, phone, text, source = "ui")
                    Toast.makeText(requireContext(), R.string.message_queued, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun copyText(label: String, value: String) {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(requireContext(), R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
