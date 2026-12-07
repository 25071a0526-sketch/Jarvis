package com.jarvis.assistant

import com.jarvis.assistant.accessibility.SecurePolicy
import com.jarvis.assistant.data.Prefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurePolicyTest {

    @Test
    fun seededBlocklistPackagesAreBlocked() {
        for (pkg in Prefs.SEED_BLOCKLIST) {
            assertTrue("Expected $pkg to be blocked", SecurePolicy.isBlocked(pkg, Prefs.SEED_BLOCKLIST))
        }
    }

    @Test
    fun indianPaymentBankingAndAuthAppsAreBlocked() {
        val criticalApps = listOf(
            "net.one97.paytm",
            "com.phonepe.app",
            "com.google.android.apps.nbu.paisa.user",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "in.amazon.mShop.android.shopping",
            "com.sbi.lotusintouch",
            "com.snapwork.hdfc",
            "com.csam.icici.bank.imobile",
            "com.axis.mobile",
            "com.msf.kbank.mobile",
            "com.google.android.apps.walletnfcrel",
            "com.samsung.android.spay",
            "com.onepassword.android",
            "com.x8bit.bitwarden",
            "com.lastpass.lpandroid",
            "com.authy.authy",
            "com.google.android.apps.authenticator2"
        )
        for (pkg in criticalApps) {
            assertTrue("Expected $pkg to be blocked", SecurePolicy.isBlocked(pkg, emptySet()))
        }
    }

    @Test
    fun keywordLabelAndDynamicUpiDetection() {
        assertFalse(SecurePolicy.isBlocked("com.android.settings", Prefs.SEED_BLOCKLIST))
        assertFalse(SecurePolicy.isBlocked("com.android.chrome", Prefs.SEED_BLOCKLIST))
        assertFalse(SecurePolicy.isBlocked("com.whatsapp", Prefs.SEED_BLOCKLIST, appLabel = "WhatsApp"))

        // Package keywords
        assertTrue(SecurePolicy.isBlocked("com.example.mybank.app", emptySet()))
        assertTrue(SecurePolicy.isBlocked("com.foo.wallet", emptySet()))
        assertTrue(SecurePolicy.isBlocked("com.x.authenticator", emptySet()))
        assertTrue(SecurePolicy.isBlocked("com.y.vaultpro", emptySet()))
        assertTrue(SecurePolicy.isBlocked("com.z.yono.lite", emptySet()))
        assertTrue(SecurePolicy.isBlocked("com.app.demat", emptySet()))

        // Label keywords
        assertTrue(SecurePolicy.isBlocked("com.custom.app", emptySet(), appLabel = "Quick Loan Pro"))
        assertTrue(SecurePolicy.isBlocked("com.custom.app", emptySet(), appLabel = "My Paisa"))

        // Dynamic upi://pay resolution
        assertTrue(
            SecurePolicy.isBlocked(
                packageName = "com.custom.merchant",
                blocklist = emptySet(),
                dynamicUpiPackages = setOf("com.custom.merchant")
            )
        )
    }
}
