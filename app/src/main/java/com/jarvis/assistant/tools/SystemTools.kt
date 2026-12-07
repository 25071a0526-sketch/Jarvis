package com.jarvis.assistant.tools

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.KeyEvent
import com.jarvis.assistant.accessibility.AccessibilityGateway
import com.jarvis.assistant.accessibility.DispatchResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

interface SystemToolsApi {
    fun setTorch(on: Boolean): DispatchResult
    fun setVolume(level: Int, stream: String = "music"): DispatchResult
    fun setAlarm(hour: Int, minute: Int, label: String): DispatchResult
    fun setTimer(seconds: Int, label: String): DispatchResult = DispatchResult("Timer not supported.", false)
    fun cancelAlarm(label: String): DispatchResult = DispatchResult("Cancel alarm not supported.", false)
    fun setBrightness(level: Int): DispatchResult = DispatchResult("Brightness not supported.", false)
    fun setRinger(mode: String): DispatchResult = DispatchResult("Ringer not supported.", false)
    fun calendarInsert(title: String, startMillis: Long, durationMin: Int): DispatchResult =
        DispatchResult("Calendar not supported.", false)
    fun mediaControl(command: String): DispatchResult = DispatchResult("Media control not supported.", false)
    fun deviceInfo(kind: String): DispatchResult = DispatchResult("Info unavailable.", false)
    fun openSettingsPage(page: String): DispatchResult = DispatchResult("Settings unavailable.", false)
    fun openUrl(url: String): DispatchResult = DispatchResult("Browser unavailable.", false)
}

class SystemTools(
    context: Context,
    private val gateway: AccessibilityGateway
) : SystemToolsApi {
    private val appContext = context.applicationContext

    override fun setTorch(on: Boolean): DispatchResult {
        return try {
            val cm = appContext.getSystemService(CameraManager::class.java)
                ?: return DispatchResult("I can't control the torch.", false)
            var backFlashId: String? = null
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    backFlashId = id
                    break
                }
            }
            if (backFlashId == null) {
                return DispatchResult("I can't control the torch.", false)
            }
            cm.setTorchMode(backFlashId, on)
            DispatchResult(if (on) "Torch on." else "Torch off.", true)
        } catch (_: Exception) {
            DispatchResult("I can't control the torch.", false)
        }
    }

    override fun setVolume(level: Int, stream: String): DispatchResult {
        return try {
            val am = appContext.getSystemService(AudioManager::class.java)
                ?: return DispatchResult("I can't adjust volume.", false)
            val streamType = when (stream.lowercase(Locale.US)) {
                "ring" -> AudioManager.STREAM_RING
                "alarm" -> AudioManager.STREAM_ALARM
                "notification", "notif" -> AudioManager.STREAM_NOTIFICATION
                "call", "voice" -> AudioManager.STREAM_VOICE_CALL
                else -> AudioManager.STREAM_MUSIC
            }
            val maxVol = am.getStreamMaxVolume(streamType)
            val target = ((level.coerceIn(0, 100) / 100f) * maxVol).roundToInt()
            am.setStreamVolume(streamType, target, 0)
            DispatchResult("${stream.replaceFirstChar { it.uppercase() }} volume set.", true)
        } catch (_: Exception) {
            DispatchResult("I can't adjust volume.", false)
        }
    }

    override fun setBrightness(level: Int): DispatchResult {
        if (!Settings.System.canWrite(appContext)) {
            return DispatchResult("I need Modify System Settings permission to change brightness.", false)
        }
        return try {
            val clamped = ((level.coerceIn(0, 100) / 100f) * 255f).roundToInt().coerceIn(1, 255)
            Settings.System.putInt(
                appContext.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                appContext.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                clamped
            )
            DispatchResult("Brightness set to ${level.coerceIn(0, 100)}%.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't change brightness.", false)
        }
    }

    override fun setRinger(mode: String): DispatchResult {
        return try {
            val norm = mode.lowercase(Locale.US)
            if (norm == "dnd_on" || norm == "dnd_off") {
                val nm = appContext.getSystemService(NotificationManager::class.java)
                    ?: return DispatchResult("Notification service unavailable.", false)
                if (!nm.isNotificationPolicyAccessGranted) {
                    return DispatchResult("I need Do Not Disturb access permission.", false)
                }
                val filter = if (norm == "dnd_on") {
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY
                } else {
                    NotificationManager.INTERRUPTION_FILTER_ALL
                }
                nm.setInterruptionFilter(filter)
                return DispatchResult(if (norm == "dnd_on") "Do Not Disturb on." else "Do Not Disturb off.", true)
            }

            val am = appContext.getSystemService(AudioManager::class.java)
                ?: return DispatchResult("Audio service unavailable.", false)
            val nm = appContext.getSystemService(NotificationManager::class.java)
            val ringerMode = when (norm) {
                "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
                "silent" -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            if (ringerMode == AudioManager.RINGER_MODE_SILENT &&
                nm != null && !nm.isNotificationPolicyAccessGranted
            ) {
                return DispatchResult("I need Do Not Disturb access for silent mode.", false)
            }
            am.ringerMode = ringerMode
            DispatchResult("Ringer set to $norm.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't change the ringer mode.", false)
        }
    }

    override fun setAlarm(hour: Int, minute: Int, label: String): DispatchResult {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (appContext.packageManager.resolveActivity(intent, 0) == null) {
                return DispatchResult("I couldn't set that alarm.", false)
            }
            launchSystemIntent(intent)
            DispatchResult("Alarm set.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't set that alarm.", false)
        }
    }

    override fun setTimer(seconds: Int, label: String): DispatchResult {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86400))
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (appContext.packageManager.resolveActivity(intent, 0) == null) {
                return DispatchResult("I couldn't set that timer.", false)
            }
            launchSystemIntent(intent)
            DispatchResult("Timer set.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't set that timer.", false)
        }
    }

    override fun cancelAlarm(label: String): DispatchResult {
        return try {
            val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
                if (label.isNotBlank()) {
                    putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
                    putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
                } else {
                    putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (appContext.packageManager.resolveActivity(intent, 0) == null) {
                return DispatchResult("I couldn't cancel that alarm.", false)
            }
            launchSystemIntent(intent)
            DispatchResult("Alarm dismissed.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't cancel that alarm.", false)
        }
    }

    override fun calendarInsert(title: String, startMillis: Long, durationMin: Int): DispatchResult {
        return try {
            val endMillis = startMillis + (durationMin.coerceIn(5, 1440) * 60_000L)
            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title.take(120))
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (appContext.packageManager.resolveActivity(intent, 0) == null) {
                return DispatchResult("No calendar app found.", false)
            }
            launchSystemIntent(intent)
            DispatchResult("Opening calendar for $title.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't open the calendar.", false)
        }
    }

    override fun mediaControl(command: String): DispatchResult {
        return try {
            val am = appContext.getSystemService(AudioManager::class.java)
                ?: return DispatchResult("Media service unavailable.", false)
            val keyCode = when (command.lowercase(Locale.US)) {
                "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            DispatchResult("Done.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't control media playback.", false)
        }
    }

    override fun deviceInfo(kind: String): DispatchResult {
        return when (kind.lowercase(Locale.US)) {
            "battery" -> {
                val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
                val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                if (pct >= 0) {
                    val ch = if (charging) " and charging" else ""
                    DispatchResult("Battery is at $pct%$ch.", true)
                } else {
                    DispatchResult("Battery info unavailable.", false)
                }
            }
            "storage" -> {
                val stat = StatFs(Environment.getDataDirectory().path)
                val freeGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
                val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)
                DispatchResult("Storage: ${"%.1f".format(freeGb)} GB free of ${"%.1f".format(totalGb)} GB.", true)
            }
            "time" -> {
                val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
                DispatchResult("It is ${fmt.format(Date())}.", true)
            }
            "date" -> {
                val fmt = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault())
                DispatchResult("Today is ${fmt.format(Date())}.", true)
            }
            else -> DispatchResult("Info unavailable.", false)
        }
    }

    override fun openSettingsPage(page: String): DispatchResult {
        val action = when (page.lowercase(Locale.US)) {
            "wifi", "wi-fi", "internet" -> Settings.Panel.ACTION_WIFI
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "dnd" -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return try {
            val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            launchSystemIntent(intent)
            DispatchResult("Opening $page settings.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't open settings.", false)
        }
    }

    override fun openUrl(url: String): DispatchResult {
        val clean = url.trim()
        if (!clean.startsWith("https://", ignoreCase = true) &&
            !clean.startsWith("http://", ignoreCase = true)
        ) {
            return DispatchResult("Invalid URL.", false)
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            launchSystemIntent(intent)
            DispatchResult("Opening in browser.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't open that link.", false)
        }
    }

    private fun launchSystemIntent(intent: Intent) {
        val started = if (gateway.isConnected) {
            gateway.startActivityFromService(intent)
        } else {
            false
        }
        if (!started) {
            appContext.startActivity(intent)
        }
    }
}
