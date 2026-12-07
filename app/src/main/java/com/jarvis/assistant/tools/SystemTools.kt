package com.jarvis.assistant.tools

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.AlarmClock
import com.jarvis.assistant.accessibility.AccessibilityGateway
import com.jarvis.assistant.accessibility.DispatchResult
import kotlin.math.roundToInt

interface SystemToolsApi {
    fun setTorch(on: Boolean): DispatchResult
    fun setVolume(level: Int): DispatchResult
    fun setAlarm(hour: Int, minute: Int, label: String): DispatchResult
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

    override fun setVolume(level: Int): DispatchResult {
        return try {
            val am = appContext.getSystemService(AudioManager::class.java)
                ?: return DispatchResult("I can't adjust volume.", false)
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = ((level.coerceIn(0, 100) / 100f) * maxVol).roundToInt()
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            DispatchResult("Volume set.", true)
        } catch (_: Exception) {
            DispatchResult("I can't adjust volume.", false)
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
            val started = if (gateway.isConnected) {
                gateway.startActivityFromService(intent)
            } else {
                false
            }
            if (!started) {
                appContext.startActivity(intent)
            }
            DispatchResult("Alarm set.", true)
        } catch (_: Exception) {
            DispatchResult("I couldn't set that alarm.", false)
        }
    }
}
