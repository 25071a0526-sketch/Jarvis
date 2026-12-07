package com.jarvis.assistant

import com.jarvis.assistant.accessibility.ScreenGuard
import com.jarvis.assistant.accessibility.ScreenGuardResult
import com.jarvis.assistant.accessibility.ScreenNode
import com.jarvis.assistant.accessibility.ScreenSnapshot
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenGuardTest {

    @Test
    fun blocksFlagSecureAndPasswordFields() {
        val secureRes = ScreenGuard.inspect(ScreenSnapshot(isFlagSecure = true, root = ScreenNode(text = "Home")))
        assertTrue(secureRes is ScreenGuardResult.Blocked)

        val pwdTree = ScreenSnapshot(
            isFlagSecure = false,
            root = ScreenNode(
                children = listOf(
                    ScreenNode(text = "Login"),
                    ScreenNode(isPassword = true, hintText = "Secret")
                )
            )
        )
        assertTrue(ScreenGuard.inspect(pwdTree) is ScreenGuardResult.Blocked)
    }

    @Test
    fun blocksPaymentOtpPinAndCardScreens() {
        val sensitiveTexts = listOf(
            "Proceed to pay",
            "Send money",
            "Confirm payment",
            "Buy now",
            "Place order",
            "Enter UPI PIN",
            "Enter OTP to verify",
            "Pay ₹500"
        )
        for (txt in sensitiveTexts) {
            val snap = ScreenSnapshot(
                root = ScreenNode(children = listOf(ScreenNode(text = txt)))
            )
            assertTrue("Expected block for '$txt'", ScreenGuard.inspect(snap) is ScreenGuardResult.Blocked)
        }

        val cardIdSnap = ScreenSnapshot(
            root = ScreenNode(
                children = listOf(ScreenNode(viewIdResourceName = "com.shop:id/card_number_input"))
            )
        )
        assertTrue(ScreenGuard.inspect(cardIdSnap) is ScreenGuardResult.Blocked)
    }

    @Test
    fun allowsSafeScreens() {
        val safeSnap = ScreenSnapshot(
            isFlagSecure = false,
            root = ScreenNode(
                text = "Settings",
                children = listOf(
                    ScreenNode(text = "Display"),
                    ScreenNode(text = "Sound & vibration"),
                    ScreenNode(contentDescription = "Search settings")
                )
            )
        )
        assertTrue(ScreenGuard.inspect(safeSnap) is ScreenGuardResult.Safe)
    }
}
