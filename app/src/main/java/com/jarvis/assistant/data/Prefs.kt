package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class Prefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _changes = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val changes: Flow<String> = _changes.asSharedFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null) {
            _changes.tryEmit(key)
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    var primaryWakeName: String
        get() = prefs.getString(KEY_PRIMARY_WAKE_NAME, DEFAULT_PRIMARY_WAKE_NAME)
            ?: DEFAULT_PRIMARY_WAKE_NAME
        set(value) {
            prefs.edit().putString(KEY_PRIMARY_WAKE_NAME, value).apply()
        }

    var wakeNames: Set<String>
        get() {
            val raw = prefs.getStringSet(KEY_WAKE_NAMES, null)
            if (raw == null) {
                val seeded = HashSet(DEFAULT_WAKE_NAMES)
                prefs.edit().putStringSet(KEY_WAKE_NAMES, HashSet(seeded)).apply()
                return seeded
            }
            return HashSet(raw)
        }
        set(value) {
            prefs.edit().putStringSet(KEY_WAKE_NAMES, HashSet(value)).apply()
        }

    var ttsVoice: String
        get() = prefs.getString(KEY_TTS_VOICE, DEFAULT_TTS_VOICE) ?: DEFAULT_TTS_VOICE
        set(value) {
            prefs.edit().putString(KEY_TTS_VOICE, value).apply()
        }

    var wakeServiceEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_SERVICE_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WAKE_SERVICE_ENABLED, value).apply()
        }

    var secureBlocklist: Set<String>
        get() {
            val raw = prefs.getStringSet(KEY_SECURE_BLOCKLIST, null)
            if (raw == null) {
                val seeded = HashSet(SEED_BLOCKLIST)
                prefs.edit().putStringSet(KEY_SECURE_BLOCKLIST, HashSet(seeded)).apply()
                return seeded
            }
            return HashSet(raw)
        }
        set(value) {
            prefs.edit().putStringSet(KEY_SECURE_BLOCKLIST, HashSet(value)).apply()
        }

    var shortcutCacheEnabled: Boolean
        get() = prefs.getBoolean(KEY_SHORTCUT_CACHE_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SHORTCUT_CACHE_ENABLED, value).apply()
        }

    var sttLanguage: String
        get() = prefs.getString(KEY_STT_LANGUAGE, DEFAULT_STT_LANGUAGE) ?: DEFAULT_STT_LANGUAGE
        set(value) {
            prefs.edit().putString(KEY_STT_LANGUAGE, value).apply()
        }

    var sttModelTier: String
        get() = prefs.getString(KEY_STT_MODEL_TIER, "auto") ?: "auto"
        set(value) {
            prefs.edit().putString(KEY_STT_MODEL_TIER, value).apply()
        }

    var llmModelTier: String
        get() = prefs.getString(KEY_LLM_MODEL_TIER, "auto") ?: "auto"
        set(value) {
            prefs.edit().putString(KEY_LLM_MODEL_TIER, value).apply()
        }

    var llmNCtx: Int
        get() = prefs.getInt(KEY_LLM_N_CTX, DEFAULT_LLM_N_CTX).coerceIn(512, 8192)
        set(value) {
            prefs.edit().putInt(KEY_LLM_N_CTX, value.coerceIn(512, 8192)).apply()
        }

    var warmIdleTimeoutMs: Long
        get() = prefs.getLong(KEY_WARM_IDLE_TIMEOUT_MS, DEFAULT_WARM_IDLE_TIMEOUT_MS).coerceAtLeast(10_000L)
        set(value) {
            prefs.edit().putLong(KEY_WARM_IDLE_TIMEOUT_MS, value.coerceAtLeast(10_000L)).apply()
        }

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, value).apply()
        }

    var themeMode: String
        get() = prefs.getString(KEY_THEME_MODE, "dark") ?: "dark"
        set(value) {
            prefs.edit().putString(KEY_THEME_MODE, value).apply()
        }

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()
        }

    var startOnBootEnabled: Boolean
        get() = prefs.getBoolean(KEY_START_ON_BOOT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_START_ON_BOOT, value).apply()
        }

    var alwaysListeningPromptShown: Boolean
        get() = prefs.getBoolean(KEY_ALWAYS_LISTENING_PROMPT_SHOWN, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ALWAYS_LISTENING_PROMPT_SHOWN, value).apply()
        }

    var wakeWasRunning: Boolean
        get() = prefs.getBoolean(KEY_WAKE_WAS_RUNNING, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WAKE_WAS_RUNNING, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "jarvis_prefs"
        private const val KEY_PRIMARY_WAKE_NAME = "primary_wake_name"
        private const val KEY_WAKE_NAMES = "wake_names"
        private const val KEY_TTS_VOICE = "tts_voice"
        private const val KEY_WAKE_SERVICE_ENABLED = "wake_service_enabled"
        private const val KEY_SECURE_BLOCKLIST = "secure_blocklist"
        private const val KEY_SHORTCUT_CACHE_ENABLED = "shortcut_cache_enabled"
        private const val KEY_STT_LANGUAGE = "stt_language"
        private const val KEY_STT_MODEL_TIER = "stt_model_tier"
        private const val KEY_LLM_MODEL_TIER = "llm_model_tier"
        private const val KEY_LLM_N_CTX = "llm_n_ctx"
        private const val KEY_WARM_IDLE_TIMEOUT_MS = "warm_idle_timeout_ms"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_START_ON_BOOT = "start_on_boot"
        private const val KEY_ALWAYS_LISTENING_PROMPT_SHOWN = "always_listening_prompt_shown"
        private const val KEY_WAKE_WAS_RUNNING = "wake_was_running"

        private const val DEFAULT_PRIMARY_WAKE_NAME = "Hey Jarvis"
        private const val DEFAULT_TTS_VOICE = "en_US"
        private const val DEFAULT_STT_LANGUAGE = "en"
        private const val DEFAULT_LLM_N_CTX = 4096
        private const val DEFAULT_WARM_IDLE_TIMEOUT_MS = 90_000L
        private val DEFAULT_WAKE_NAMES = setOf("Hey Jarvis", "Hey Tony", "Hey Computer")

        val SEED_BLOCKLIST: Set<String> = setOf(
            // Indian UPI & Wallets
            "net.one97.paytm",
            "com.phonepe.app",
            "com.google.android.apps.nbu.paisa.user",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "in.amazon.mShop.android.shopping",
            "com.mobikwik_new",
            "com.freecharge.android",
            // Global Wallets
            "com.google.android.apps.walletnfcrel",
            "com.google.android.apps.wallet",
            "com.samsung.android.spay",
            "com.samsung.android.samsungpay.gear",
            // Major Indian Banks
            "com.sbi.lotusintouch",
            "com.sbi.SBIFreedomPlus",
            "com.csam.icici.bank.imobile",
            "com.icicibank.pockets",
            "com.snapwork.hdfc",
            "com.axis.mobile",
            "com.msf.kbank.mobile",
            // Password Managers & Authenticators
            "com.x8bit.bitwarden",
            "com.bitwarden",
            "com.lastpass.lpandroid",
            "com.onepassword.android",
            "com.agilebits.onepassword",
            "com.authy.authy",
            "com.google.android.apps.authenticator2"
        )
    }
}
