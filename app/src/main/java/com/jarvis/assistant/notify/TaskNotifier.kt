package com.jarvis.assistant.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jarvis.assistant.R
import com.jarvis.assistant.engine.ToolCall

class TaskNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val managerCompat = NotificationManagerCompat.from(appContext)

    @Volatile
    private var isShowingRunning = false

    fun running(actionLabel: String) {
        if (!managerCompat.areNotificationsEnabled()) return
        ensureChannel()
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(appContext.getString(R.string.app_name))
            .setContentText("JARVIS: Running — $actionLabel")
            .setOnlyAlertOnce(true)
            .setOngoing(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            managerCompat.notify(NOTIF_ID, notification)
            isShowingRunning = true
        } catch (_: SecurityException) {
        }
    }

    fun done(actionLabel: String) {
        if (!managerCompat.areNotificationsEnabled()) return
        ensureChannel()
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(appContext.getString(R.string.app_name))
            .setContentText("JARVIS: Done — $actionLabel")
            .setOnlyAlertOnce(true)
            .setOngoing(false)
            .setTimeoutAfter(DONE_TIMEOUT_MS)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            managerCompat.notify(NOTIF_ID, notification)
            isShowingRunning = false
        } catch (_: SecurityException) {
        }
    }

    fun cancelAll() {
        if (isShowingRunning) {
            isShowingRunning = false
            try {
                managerCompat.cancel(NOTIF_ID)
            } catch (_: SecurityException) {
            }
        }
    }

    private fun ensureChannel() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.task_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_task"
        private const val NOTIF_ID = 2001
        private const val DONE_TIMEOUT_MS = 3000L
    }
}

object ActionLabels {
    fun forCall(call: ToolCall): String? = when (call) {
        is ToolCall.OpenApp -> "Opening ${call.appName}…"
        is ToolCall.TapText -> "Tapping…"
        is ToolCall.TapDesc -> "Tapping…"
        is ToolCall.TapId -> "Tapping…"
        is ToolCall.TapIndex -> "Tapping…"
        is ToolCall.LongPress -> "Long pressing…"
        is ToolCall.TapXy -> "Tapping…"
        is ToolCall.TypeText -> "Typing…"
        is ToolCall.ClearText -> "Clearing text…"
        is ToolCall.PressEnter -> "Submitting…"
        is ToolCall.ScrollUntilVisible -> "Scrolling…"
        is ToolCall.Swipe -> "Swiping…"
        is ToolCall.Navigate -> "Navigating…"
        is ToolCall.ReadScreen -> "Reading screen…"
        is ToolCall.OpenUrl -> "Opening link…"
        is ToolCall.OpenSettings -> "Opening settings…"
        is ToolCall.CallContact -> "Calling ${call.name}…"
        is ToolCall.DialNumber -> "Dialing…"
        is ToolCall.AnswerCall -> "Answering call…"
        is ToolCall.EndCall -> "Ending call…"
        is ToolCall.SendSms -> "Sending SMS…"
        is ToolCall.WhatsAppMessage -> "Messaging ${call.recipient}…"
        is ToolCall.WhatsAppCall -> "Calling ${call.recipient}…"
        is ToolCall.FileOp -> "Managing files…"
        is ToolCall.SetTorch -> "Toggling torch…"
        is ToolCall.SetAlarm -> "Setting alarm…"
        is ToolCall.CancelAlarm -> "Cancelling alarm…"
        is ToolCall.SetTimer -> "Setting timer…"
        is ToolCall.SetVolume -> "Setting volume…"
        is ToolCall.SetBrightness -> "Setting brightness…"
        is ToolCall.SetRinger -> "Updating ringer…"
        is ToolCall.CalendarInsert -> "Creating event…"
        is ToolCall.MediaControl -> "Media…"
        is ToolCall.DeviceInfo -> null
        is ToolCall.ToggleConnectivity -> "Toggling ${call.target}…"
        is ToolCall.Speak, is ToolCall.Done -> null
    }
}
