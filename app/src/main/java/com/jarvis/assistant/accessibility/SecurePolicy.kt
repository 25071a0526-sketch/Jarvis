package com.jarvis.assistant.accessibility

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

/**
 * SecurePolicy v2: blocks sensitive financial, UPI, banking, wallet, password-manager,
 * and authenticator apps via:
 *  1) Verified static package list
 *  2) Runtime dynamic detection (upi://pay intent handlers + package/label keywords)
 *  3) User-extendable blocklist in Prefs
 */
object SecurePolicy {
    val STATIC_BLOCKED_PACKAGES: Set<String> = setOf(
        // Indian UPI & Wallets
        "net.one97.paytm",
        "net.one97.paytm.mall",
        "com.phonepe.app",
        "com.phonepe.app.business",
        "com.google.android.apps.nbu.paisa.user", // Google Pay (Tez)
        "in.org.npci.upiapp",                    // BHIM
        "com.dreamplug.androidapp",              // CRED
        "in.amazon.mShop.android.shopping",      // Amazon / Amazon Pay
        "com.mobikwik_new",
        "com.freecharge.android",
        // Global Wallets
        "com.google.android.apps.walletnfcrel",  // Google Wallet
        "com.google.android.apps.wallet",
        "com.samsung.android.spay",              // Samsung Pay / Wallet
        "com.samsung.android.samsungpay.gear",
        // Major Indian Bank & Brokerage Apps
        "com.sbi.lotusintouch",                  // SBI YONO
        "com.sbi.SBIFreedomPlus",
        "com.sbi.yono",
        "com.snapwork.hdfc",                     // HDFC Bank
        "com.hdfc.payzapp",                      // PayZapp
        "com.csam.icici.bank.imobile",           // ICICI iMobile
        "com.icicibank.pockets",
        "com.axis.mobile",                       // Axis Mobile
        "com.msf.kbank.mobile",                  // Kotak
        "com.kotak.bank",
        "com.fss.pnbpsp",
        "com.bankofbaroda.mconnect",
        "com.canarabank.mobility",
        "com.fss.indus",
        "com.idfcfirstbank.optimus",
        "money.jupiter",
        "com.epifi.paisa",
        "com.nextbillion.groww",
        "com.zerodha.kite3",
        // Password Managers & Authenticators
        "com.onepassword.android",
        "com.agilebits.onepassword",
        "com.x8bit.bitwarden",
        "com.bitwarden",
        "com.lastpass.lpandroid",
        "com.authy.authy",
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator"
    )

    val SENSITIVE_KEYWORDS: List<String> = listOf(
        "bank",
        "pay",
        "paisa",
        "upi",
        "wallet",
        "vault",
        "password",
        "authenticator",
        "otp",
        "yono",
        "finance",
        "credit",
        "loan",
        "demat",
        "trade",
        "bitwarden",
        "lastpass",
        "onepassword"
    )

    fun isBlocked(
        packageName: String,
        blocklist: Set<String>,
        appLabel: String? = null,
        dynamicUpiPackages: Set<String> = emptySet()
    ): Boolean {
        if (packageName.isBlank()) return false
        if (packageName in STATIC_BLOCKED_PACKAGES) return true
        if (packageName in blocklist) return true
        if (packageName in dynamicUpiPackages) return true

        val lowerPkg = packageName.lowercase(Locale.US)
        if (SENSITIVE_KEYWORDS.any { lowerPkg.contains(it) }) return true

        if (!appLabel.isNullOrBlank()) {
            val lowerLabel = appLabel.lowercase(Locale.US)
            if (SENSITIVE_KEYWORDS.any { lowerLabel.contains(it) }) return true
        }
        return false
    }
}

interface DynamicPackageRiskSource {
    fun upiPackages(): Set<String>
    fun appLabelFor(packageName: String): String?
}

class AndroidPackageRiskSource(context: Context) : DynamicPackageRiskSource {
    private val pm = context.applicationContext.packageManager

    @Volatile
    private var cachedUpiPackages: Set<String>? = null

    override fun upiPackages(): Set<String> {
        cachedUpiPackages?.let { return it }
        val resolved = try {
            val upiIntent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
            pm.queryIntentActivities(upiIntent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        } catch (_: Throwable) {
            emptySet()
        }
        cachedUpiPackages = resolved
        return resolved
    }

    override fun appLabelFor(packageName: String): String? {
        return try {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info)?.toString()
        } catch (_: Throwable) {
            null
        }
    }

    fun invalidateCache() {
        cachedUpiPackages = null
    }
}
