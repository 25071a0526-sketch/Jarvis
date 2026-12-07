package com.jarvis.assistant.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Manages transient audio focus (duck/pause media while JARVIS listens/speaks)
 * and selects preferred Bluetooth/headset mic devices when available.
 */
class AudioFocusHelper(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    @Volatile
    private var activeRequest: AudioFocusRequest? = null

    fun requestTransientFocus(): Boolean {
        val am = audioManager ?: return false
        abandonFocus()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { }
            .build()
        activeRequest = req
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun abandonFocus() {
        val am = audioManager ?: return
        val req = activeRequest ?: return
        activeRequest = null
        try {
            am.abandonAudioFocusRequest(req)
        } catch (_: Throwable) {
        }
    }

    fun findPreferredInputDevice(): AudioDeviceInfo? {
        val am = audioManager ?: return null
        val inputs = try {
            am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        } catch (_: Throwable) {
            return null
        }
        val priorityTypes = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET
        )
        for (type in priorityTypes) {
            val match = inputs.firstOrNull { it.type == type }
            if (match != null) return match
        }
        return null
    }
}
