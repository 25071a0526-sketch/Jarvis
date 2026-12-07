package com.jarvis.assistant.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.accessibility.AccessibilityGateway
import java.util.Locale

data class ContactEntry(val displayName: String, val phoneNumber: String)

sealed interface ContactMatch {
    data class ExactOrSingle(val entry: ContactEntry) : ContactMatch
    data class Ambiguous(val candidates: List<ContactEntry>) : ContactMatch
    data object NotFound : ContactMatch
    data object PermissionMissing : ContactMatch
}

interface CommsToolsApi {
    fun resolveContact(query: String): ContactMatch
    fun placeCall(number: String): Pair<Boolean, String>
    fun dialNumber(number: String): Pair<Boolean, String>
    fun answerCall(): Pair<Boolean, String>
    fun endCall(): Pair<Boolean, String>
    fun sendSms(number: String, body: String): Pair<Boolean, String>
    fun openWhatsAppChat(numberOrName: String, body: String?): Pair<Boolean, String>
}

class CommsTools(
    context: Context,
    private val gateway: AccessibilityGateway
) : CommsToolsApi {
    private val appContext = context.applicationContext

    override fun resolveContact(query: String): ContactMatch {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return ContactMatch.PermissionMissing
        }
        val entries = loadContactsInMemory()
        return matchContact(query, entries)
    }

    private fun loadContactsInMemory(): List<ContactEntry> {
        val out = ArrayList<ContactEntry>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim() else null
                    val num = if (numIdx >= 0) cursor.getString(numIdx)?.trim() else null
                    if (!name.isNullOrEmpty() && !num.isNullOrEmpty()) {
                        out.add(ContactEntry(name, num))
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    @SuppressLint("MissingPermission")
    override fun placeCall(number: String): Pair<Boolean, String> {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false to "I need phone call permission."
        }
        return try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(number)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = if (gateway.isConnected) gateway.startActivityFromService(intent) else false
            if (!ok) appContext.startActivity(intent)
            true to "Calling."
        } catch (_: Throwable) {
            false to "I couldn't place that call."
        }
    }

    override fun dialNumber(number: String): Pair<Boolean, String> {
        return try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = if (gateway.isConnected) gateway.startActivityFromService(intent) else false
            if (!ok) appContext.startActivity(intent)
            true to "Dialing."
        } catch (_: Throwable) {
            false to "I couldn't open the dialer."
        }
    }

    @SuppressLint("MissingPermission")
    override fun answerCall(): Pair<Boolean, String> {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ANSWER_PHONE_CALLS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false to "I need permission to answer calls."
        }
        return try {
            val tm = appContext.getSystemService(TelecomManager::class.java)
                ?: return false to "Telecom service unavailable."
            @Suppress("DEPRECATION")
            tm.acceptRingingCall()
            true to "Call answered."
        } catch (_: Throwable) {
            false to "I couldn't answer the call."
        }
    }

    @SuppressLint("MissingPermission")
    override fun endCall(): Pair<Boolean, String> {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ANSWER_PHONE_CALLS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false to "I need permission to end calls."
        }
        return try {
            val tm = appContext.getSystemService(TelecomManager::class.java)
                ?: return false to "Telecom service unavailable."
            @Suppress("DEPRECATION")
            val ended = tm.endCall()
            if (ended) true to "Call ended." else false to "No active call to end."
        } catch (_: Throwable) {
            false to "I couldn't end the call."
        }
    }

    override fun sendSms(number: String, body: String): Pair<Boolean, String> {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false to "I need SMS permission."
        }
        if (body.isBlank()) {
            return false to "The message is empty."
        }
        return try {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            } ?: return false to "SMS service unavailable."

            val parts = smsManager.divideMessage(body)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(number, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(number, null, body, null, null)
            }
            true to "Message sent."
        } catch (_: Throwable) {
            false to "I couldn't send that SMS."
        }
    }

    override fun openWhatsAppChat(numberOrName: String, body: String?): Pair<Boolean, String> {
        return try {
            val digits = numberOrName.filter { it.isDigit() }
            val intent = if (digits.length >= 7) {
                val url = buildString {
                    append("https://wa.me/").append(digits)
                    if (!body.isNullOrBlank()) {
                        append("?text=").append(Uri.encode(body))
                    }
                }
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                appContext.packageManager.getLaunchIntentForPackage("com.whatsapp")?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } ?: return false to "WhatsApp is not installed."
            }
            val ok = if (gateway.isConnected) gateway.startActivityFromService(intent) else false
            if (!ok) appContext.startActivity(intent)
            true to "Opened WhatsApp."
        } catch (_: Throwable) {
            false to "I couldn't open WhatsApp."
        }
    }

    companion object {
        fun matchContact(query: String, entries: List<ContactEntry>): ContactMatch {
            val q = query.trim().lowercase(Locale.US)
            if (q.isEmpty() || entries.isEmpty()) return ContactMatch.NotFound

            val exact = entries.filter { it.displayName.lowercase(Locale.US) == q }
                .distinctBy { it.phoneNumber.filter { c -> c.isDigit() } }
            if (exact.size == 1) return ContactMatch.ExactOrSingle(exact.first())
            if (exact.size > 1) return ContactMatch.Ambiguous(exact.take(3))

            val starts = entries.filter { it.displayName.lowercase(Locale.US).startsWith(q) }
                .distinctBy { it.phoneNumber.filter { c -> c.isDigit() } }
            if (starts.size == 1) return ContactMatch.ExactOrSingle(starts.first())
            if (starts.size > 1) return ContactMatch.Ambiguous(starts.take(3))

            val contains = entries.filter { it.displayName.lowercase(Locale.US).contains(q) }
                .distinctBy { it.phoneNumber.filter { c -> c.isDigit() } }
            if (contains.size == 1) return ContactMatch.ExactOrSingle(contains.first())
            if (contains.size > 1) return ContactMatch.Ambiguous(contains.take(3))

            val qSoundex = soundex(q)
            val phonetic = entries.filter { entry ->
                entry.displayName.lowercase(Locale.US).split(' ').any { part ->
                    part.isNotEmpty() && (soundex(part) == qSoundex || levenshtein(part, q) <= 2)
                }
            }.distinctBy { it.phoneNumber.filter { c -> c.isDigit() } }

            return when {
                phonetic.size == 1 -> ContactMatch.ExactOrSingle(phonetic.first())
                phonetic.size > 1 -> ContactMatch.Ambiguous(phonetic.take(3))
                else -> ContactMatch.NotFound
            }
        }

        fun soundex(s: String): String {
            val clean = s.uppercase(Locale.US).filter { it in 'A'..'Z' }
            if (clean.isEmpty()) return ""
            val first = clean[0]
            fun code(c: Char): Char = when (c) {
                'B', 'F', 'P', 'V' -> '1'
                'C', 'G', 'J', 'K', 'Q', 'S', 'X', 'Z' -> '2'
                'D', 'T' -> '3'
                'L' -> '4'
                'M', 'N' -> '5'
                'R' -> '6'
                else -> '0'
            }
            val sb = StringBuilder().append(first)
            var prev = code(first)
            for (i in 1 until clean.length) {
                val c = code(clean[i])
                if (c != '0' && c != prev) {
                    sb.append(c)
                    if (sb.length == 4) break
                }
                prev = c
            }
            while (sb.length < 4) sb.append('0')
            return sb.toString()
        }

        fun levenshtein(a: String, b: String): Int {
            if (a == b) return 0
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            var prev = IntArray(b.length + 1) { it }
            var curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
                }
                val tmp = prev
                prev = curr
                curr = tmp
            }
            return prev[b.length]
        }
    }
}
