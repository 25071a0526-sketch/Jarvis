package com.jarvis.assistant.error

import android.util.Log

object ErrorReporter {
    const val TAG = "JARVIS_ERR"

    fun e(code: String, t: Throwable? = null) {
        val msg = if (t != null) "$code ${t::class.simpleName ?: "Throwable"}" else code
        Log.e(TAG, msg)
        DiagnosticsStore.recordError(code, t)
    }

    fun w(code: String) {
        Log.w(TAG, code)
        DiagnosticsStore.recordError(code, null)
    }
}
