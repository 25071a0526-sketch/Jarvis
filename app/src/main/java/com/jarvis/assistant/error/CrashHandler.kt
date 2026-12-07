package com.jarvis.assistant.error

import android.content.Context
import android.content.Intent
import com.jarvis.assistant.ui.MainActivity

/**
 * Global uncaught-exception handler that logs only an error code and class/line summary
 * (never user content) and attempts clean UI recovery.
 */
class CrashHandler(
    private val context: Context,
    private val onRecover: () -> Unit,
    private val previous: Thread.UncaughtExceptionHandler? = Thread.getDefaultUncaughtExceptionHandler()
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            val topFrame = throwable.stackTrace.firstOrNull()
            val summary = if (topFrame != null) {
                "E99_CRASH_${throwable::class.simpleName}_${topFrame.fileName}:${topFrame.lineNumber}"
            } else {
                "E99_CRASH_${throwable::class.simpleName}"
            }
            ErrorReporter.e(summary, throwable)
            onRecover()

            val intent = Intent(context.applicationContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.applicationContext.startActivity(intent)
        } catch (_: Throwable) {
        } finally {
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        fun install(context: Context, onRecover: () -> Unit) {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is CrashHandler) return
            Thread.setDefaultUncaughtExceptionHandler(
                CrashHandler(context.applicationContext, onRecover, current)
            )
        }
    }
}
