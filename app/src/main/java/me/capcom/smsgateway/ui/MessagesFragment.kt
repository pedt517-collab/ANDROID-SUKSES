package me.capcom.smsgateway.ui

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import me.capcom.smsgateway.R
import me.capcom.smsgateway.data.dao.MessageDao
import me.capcom.smsgateway.data.entities.MessageEntity
import me.capcom.smsgateway.data.entities.ProcessingState
import me.capcom.smsgateway.databinding.DialogSendSmsBinding
import me.capcom.smsgateway.databinding.FragmentMessagesBinding
import me.capcom.smsgateway.databinding.ItemMessageBinding
import me.capcom.smsgateway.modules.firebase.FirestoreSyncRepository
import me.capcom.smsgateway.modules.messages.SmsService
import org.koin.android.ext.android.inject
import java.text.DateFormat
import java.util.Date

class MessagesFragment : Fragment() {
    private var _binding: FragmentMessagesBinding? = null
    private val binding get() = _binding!!

    private val messageDao: MessageDao by inject()
    private val smsService: SmsService by inject()
    private val firestoreSync: FirestoreSyncRepository by inject()

    private val adapter = MessagesAdapter()
    private var localMessages: List<MessageEntity> = emptyList()
    private var cloudMessages: List<MessageEntity> = emptyList()
    private var selectedFilter: ProcessingState? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMessagesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.recyclerMessages.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerMessages.adapter = adapter

        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            selectedFilter = when (checkedIds.firstOrNull()) {
                R.id.chipPending -> ProcessingState.Pending
                R.id.chipSent -> ProcessingState.Sent
                R.id.chipDelivered -> ProcessingState.Delivered
                R.id.chipFailed -> ProcessingState.Failed
                else -> null
            }
            applyFilter()
        }

        binding.fabSendSms.setOnClickListener {
            showSendDialog()
        }

        messageDao.observeRecent().observe(viewLifecycleOwner) { messages ->
            localMessages = messages
            applyFilter()
        }

        val uid = firestoreSync.currentUserIdOrNull()
        if (!uid.isNullOrBlank()) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    firestoreSync.observeMessages(uid)
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w("MessagesFragment", "Error observing Firestore messages", rootError)
                        }
                        .collect { synced ->
                            cloudMessages = synced.map { item ->
                                val parsedState = enumValues<ProcessingState>()
                                    .firstOrNull { it.name == item.state } ?: ProcessingState.Pending
                                val createdMillis = item.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                                val updatedMillis = item.updatedAt?.toDate()?.time ?: createdMillis
                                MessageEntity(
                                    id = item.id,
                                    phoneNumber = item.phoneNumber,
                                    text = item.text,
                                    state = parsedState,
                                    source = item.source,
                                    type = item.type,
                                    simNumber = item.simNumber?.toInt(),
                                    error = item.error,
                                    createdAt = createdMillis,
                                    updatedAt = updatedMillis
                                )
                            }
                            applyFilter()
                        }
                }
            }
        }
    }

    private fun applyFilter() {
        if (_binding == null) return
        val merged = (localMessages + cloudMessages)
            .associateBy { it.id }
            .values
            .sortedByDescending { it.createdAt }
        val filtered = selectedFilter?.let { state ->
            merged.filter { it.state == state }
        } ?: merged
        adapter.submitList(filtered)
        binding.textEmptyMessages.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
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

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class MessagesAdapter : ListAdapter<MessageEntity, MessagesAdapter.ViewHolder>(DIFF) {
        private val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemMessageBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(getItem(position), dateFormat)
        }

        class ViewHolder(private val binding: ItemMessageBinding) :
            RecyclerView.ViewHolder(binding.root) {
            fun bind(item: MessageEntity, dateFormat: DateFormat) {
                binding.textRecipient.text = item.phoneNumber
                binding.textMessageBody.text = item.text
                binding.textState.text = item.state.name
                binding.textSource.text = "${item.type} · ${item.source}"
                binding.textTimestamp.text = dateFormat.format(Date(item.createdAt))

                val colorRes = when (item.state) {
                    ProcessingState.Sent, ProcessingState.Delivered -> R.color.success
                    ProcessingState.Failed -> R.color.error
                    ProcessingState.Cancelled -> R.color.warning
                    else -> R.color.primary
                }
                binding.textState.setTextColor(
                    ContextCompat.getColor(binding.root.context, colorRes)
                )
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<MessageEntity>() {
                override fun areItemsTheSame(oldItem: MessageEntity, newItem: MessageEntity): Boolean =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: MessageEntity, newItem: MessageEntity): Boolean =
                    oldItem == newItem
            }
        }
    }
}
