package me.capcom.smsgateway.data.entities

enum class ProcessingState {
    Pending,
    Processed,
    Sent,
    Delivered,
    Failed,
    Cancelled
}
