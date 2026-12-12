package com.jarvis.assistant.wake

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.error.ErrorReporter

/**
 * Opt-in boot receiver (disabled by default via Prefs.startOnBootEnabled).
 * Does nothing unless the user explicitly opted into "Start on boot" and wake listening.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs(context)
        if (!prefs.startOnBootEnabled || !prefs.wakeServiceEnabled) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            WakeWordService.start(context)
        } catch (t: Throwable) {
            ErrorReporter.e("E19_BOOT_WAKE_START", t)
        }
    }
}
