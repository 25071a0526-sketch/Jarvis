package com.jarvis.assistant

import android.Manifest
import com.jarvis.assistant.permissions.PermissionProbe
import com.jarvis.assistant.permissions.PermissionStateRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PermissionStateRepositoryTest {

    private class FakeProbe : PermissionProbe {
        val granted = mutableSetOf<String>()
        var notifications = false
        var a11ySettings = false
        var a11yConnected = false
        var overlay = false
        var battery = false
        var writeSettings = false
        var dnd = false
        var allFiles = false

        override fun hasPermission(permission: String): Boolean = permission in granted
        override fun isNotificationsGranted(): Boolean = notifications
        override fun isAccessibilityEnabledInSettings(): Boolean = a11ySettings
        override fun isAccessibilityConnected(): Boolean = a11yConnected
        override fun canDrawOverlays(): Boolean = overlay
        override fun isBatteryOptimizationExempt(): Boolean = battery
        override fun canWriteSettings(): Boolean = writeSettings
        override fun isNotificationPolicyAccessGranted(): Boolean = dnd
        override fun hasAllFilesAccess(): Boolean = allFiles
    }

    @Test
    fun refreshesOnPermissionChangeServiceConnectAndModelsReady() = runTest(UnconfinedTestDispatcher()) {
        val probe = FakeProbe()
        val a11yFlow = MutableStateFlow(false)
        val modelsFlow = MutableStateFlow(false)
        val repo = PermissionStateRepository(
            probe = probe,
            accessibilityConnectedFlow = a11yFlow,
            modelsReadyFlow = modelsFlow,
            scope = backgroundScope
        )

        assertFalse(repo.state.value.microphone)
        assertFalse(repo.state.value.accessibilityConnected)
        assertFalse(repo.state.value.modelsReady)

        // Simulate enabled in Settings but service not connected
        probe.a11ySettings = true
        repo.refresh()
        assertTrue(repo.state.value.accessibilityEnabledInSettings)
        assertFalse(repo.state.value.accessibilityConnected)
        assertTrue(repo.state.value.accessibilityEnabledButNotConnected)

        // Service connects
        a11yFlow.value = true
        assertTrue(repo.state.value.accessibilityConnected)
        assertFalse(repo.state.value.accessibilityEnabledButNotConnected)

        // Permissions granted + models ready
        probe.granted.add(Manifest.permission.RECORD_AUDIO)
        probe.granted.add(Manifest.permission.READ_CONTACTS)
        probe.granted.add(Manifest.permission.CALL_PHONE)
        probe.granted.add(Manifest.permission.SEND_SMS)
        probe.granted.add(Manifest.permission.ANSWER_PHONE_CALLS)
        probe.notifications = true
        probe.overlay = true
        probe.battery = true
        probe.writeSettings = true
        probe.dnd = true
        probe.allFiles = true
        repo.refresh()
        modelsFlow.value = true

        val s = repo.state.value
        assertTrue(s.microphone)
        assertTrue(s.notifications)
        assertTrue(s.overlay)
        assertTrue(s.batteryOptimizationExempt)
        assertTrue(s.writeSettings)
        assertTrue(s.notificationPolicyAccess)
        assertTrue(s.allFilesAccess)
        assertTrue(s.contacts)
        assertTrue(s.callPhone)
        assertTrue(s.sendSms)
        assertTrue(s.answerCalls)
        assertTrue(s.modelsReady)

        // Service disconnects / interrupted
        a11yFlow.value = false
        assertFalse(repo.state.value.accessibilityConnected)
    }
}
