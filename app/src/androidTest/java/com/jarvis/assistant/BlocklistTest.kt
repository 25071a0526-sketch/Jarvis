package com.jarvis.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jarvis.assistant.accessibility.AppLookup
import com.jarvis.assistant.accessibility.DispatchListener
import com.jarvis.assistant.accessibility.DispatchResult
import com.jarvis.assistant.accessibility.Dispatcher
import com.jarvis.assistant.accessibility.ResolvedApp
import com.jarvis.assistant.data.Prefs
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.SwipeDirection
import com.jarvis.assistant.engine.ToolCall
import com.jarvis.assistant.fakes.FakeAccessibilityGateway
import com.jarvis.assistant.fakes.FakeConsentGate
import com.jarvis.assistant.session.SessionTimeouts
import com.jarvis.assistant.tools.SystemToolsApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlocklistTest {
    private lateinit var context: Context
    private lateinit var prefs: Prefs

    private val noopListener = object : DispatchListener {
        override fun onConfirming() {}
        override fun onActing(call: ToolCall) {}
    }

    private val fakeSystemTools = object : SystemToolsApi {
        override fun setTorch(on: Boolean) = DispatchResult("Torch on.", true)
        override fun setVolume(level: Int, stream: String) = DispatchResult("Volume set.", true)
        override fun setAlarm(hour: Int, minute: Int, label: String) = DispatchResult("Alarm set.", true)
    }

    private val allTools = listOf(
        ToolCall.OpenApp("Chrome"),
        ToolCall.TapText("OK"),
        ToolCall.TypeText("hi"),
        ToolCall.Swipe(SwipeDirection.UP),
        ToolCall.Navigate(NavTarget.HOME),
        ToolCall.SetTorch(true),
        ToolCall.SetAlarm(7, 0, "gym"),
        ToolCall.SetVolume(50),
        ToolCall.Speak("hello")
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = Prefs(context)
    }

    private fun makeDispatcher(
        gateway: FakeAccessibilityGateway,
        consent: FakeConsentGate = FakeConsentGate(),
        appLookup: AppLookup = object : AppLookup {
            override fun resolve(spokenName: String): ResolvedApp? =
                ResolvedApp("com.android.chrome", "Chrome")
        }
    ): Dispatcher {
        return Dispatcher(
            gateway = gateway,
            consentGate = consent,
            appResolver = appLookup,
            prefs = prefs,
            ownPackage = "com.jarvis.assistant",
            timeouts = SessionTimeouts(actMs = 500L),
            systemTools = fakeSystemTools
        )
    }

    @Test
    fun everySeededPackageAsForegroundBlocksAllTools() = runTest {
        for (blockedPkg in Prefs.SEED_BLOCKLIST) {
            for (tool in allTools) {
                val gw = FakeAccessibilityGateway(foreground = blockedPkg)
                val consent = FakeConsentGate(answer = true)
                val dispatcher = makeDispatcher(gw, consent)

                val res = dispatcher.dispatch(tool, noopListener)
                assertEquals("Failed for $blockedPkg / $tool", "This screen is protected.", res.spoken)
                assertEquals(0, gw.nodeAccessCount)
                assertEquals(0, gw.launchCount)
                assertEquals(0, consent.invocations)
                assertEquals(0, gw.overlayShowCount)
            }
        }
    }

    @Test
    fun openAppResolvingToBlockedPackageRefusesBeforeConsent() = runTest {
        val gw = FakeAccessibilityGateway(foreground = "com.android.launcher")
        val consent = FakeConsentGate(answer = true)
        val lookup = object : AppLookup {
            override fun resolve(spokenName: String) = ResolvedApp("com.phonepe.app", "PhonePe")
        }
        val dispatcher = makeDispatcher(gw, consent, lookup)

        val res = dispatcher.dispatch(ToolCall.OpenApp("PhonePe"), noopListener)
        assertEquals("That app is blocked.", res.spoken)
        assertEquals(0, consent.invocations)
        assertEquals(0, gw.launchCount)
    }

    @Test
    fun unresolvableAppRefusesBeforeConsent() = runTest {
        val gw = FakeAccessibilityGateway(foreground = "com.android.launcher")
        val consent = FakeConsentGate(answer = true)
        val lookup = object : AppLookup {
            override fun resolve(spokenName: String): ResolvedApp? = null
        }
        val dispatcher = makeDispatcher(gw, consent, lookup)

        val res = dispatcher.dispatch(ToolCall.OpenApp("Frobnitz"), noopListener)
        assertEquals("I couldn't find that app.", res.spoken)
        assertEquals(0, consent.invocations)
    }

    @Test
    fun lockedDeviceBlocksAllFiveScreenTools() = runTest {
        val screenTools = listOf(
            ToolCall.OpenApp("Chrome"),
            ToolCall.TapText("OK"),
            ToolCall.TypeText("hi"),
            ToolCall.Swipe(SwipeDirection.UP),
            ToolCall.Navigate(NavTarget.HOME)
        )
        for (tool in screenTools) {
            val gw = FakeAccessibilityGateway(locked = true)
            val consent = FakeConsentGate(answer = true)
            val dispatcher = makeDispatcher(gw, consent)
            val res = dispatcher.dispatch(tool, noopListener)
            assertEquals("Unlock your phone first.", res.spoken)
            assertEquals(0, consent.invocations)
        }
    }

    @Test
    fun protectedRootBlocksTapAndType() = runTest {
        for (tool in listOf(ToolCall.TapText("OK"), ToolCall.TypeText("hi"))) {
            val gw = FakeAccessibilityGateway(protectedRoot = true)
            val dispatcher = makeDispatcher(gw)
            val res = dispatcher.dispatch(tool, noopListener)
            assertEquals("This screen is protected.", res.spoken)
            assertEquals(0, gw.launchCount)
        }
    }

    @Test
    fun disconnectedGatewayBlocksScreenTool() = runTest {
        val gw = FakeAccessibilityGateway(connected = false)
        val dispatcher = makeDispatcher(gw)
        val res = dispatcher.dispatch(ToolCall.TapText("OK"), noopListener)
        assertEquals("Please enable the accessibility service.", res.spoken)
    }

    @Test
    fun consentDeniedAndAllowed() = runTest {
        val gwDeny = FakeAccessibilityGateway()
        val denyRes = makeDispatcher(gwDeny, FakeConsentGate(answer = false))
            .dispatch(ToolCall.TapText("Send message"), noopListener)
        assertEquals("Cancelled.", denyRes.spoken)

        val gwAllow = FakeAccessibilityGateway()
        val allowRes = makeDispatcher(gwAllow, FakeConsentGate(answer = true))
            .dispatch(ToolCall.TapText("Send message"), noopListener)
        assertEquals("Tapped.", allowRes.spoken)
    }

    @Test
    fun checkOrderRunsForegroundBlocklistFirst() = runTest {
        val gw = FakeAccessibilityGateway(
            connected = false,
            locked = true,
            foreground = "com.paytm"
        )
        val dispatcher = makeDispatcher(gw)
        val res = dispatcher.dispatch(ToolCall.OpenApp("Chrome"), noopListener)
        assertEquals("This screen is protected.", res.spoken)
        assertEquals(listOf("foregroundPackage"), gw.calls)
    }
}
