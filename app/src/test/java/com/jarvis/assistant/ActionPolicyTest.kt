package com.jarvis.assistant

import com.jarvis.assistant.accessibility.ActionPolicy
import com.jarvis.assistant.accessibility.ActionTier
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.SwipeDirection
import com.jarvis.assistant.engine.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionPolicyTest {

    @Test
    fun classifiesSafeConfirmAndBlockedTiers() {
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.OpenApp("Chrome")))
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.Swipe(SwipeDirection.UP)))
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.Navigate(NavTarget.BACK)))
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.SetTorch(true)))
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.SetVolume(50)))
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.SetAlarm(7, 30, "gym")))
        assertEquals(ActionTier.SAFE, ActionPolicy.classify(ToolCall.TapText("Next")))

        assertEquals(ActionTier.CONFIRM, ActionPolicy.classify(ToolCall.TapText("Send")))
        assertEquals(ActionTier.CONFIRM, ActionPolicy.classify(ToolCall.TapText("Delete file")))
        assertEquals(ActionTier.CONFIRM, ActionPolicy.classifyActionName("send_sms"))
        assertEquals(ActionTier.CONFIRM, ActionPolicy.classifyActionName("place_call"))
        assertEquals(ActionTier.CONFIRM, ActionPolicy.classifyActionName("delete_file"))

        assertEquals(ActionTier.BLOCKED, ActionPolicy.classify(ToolCall.TapText("Uninstall")))
        assertEquals(ActionTier.BLOCKED, ActionPolicy.classify(ToolCall.TapText("Factory reset")))
        assertEquals(ActionTier.BLOCKED, ActionPolicy.classify(ToolCall.TapText("Proceed to pay")))
        assertEquals(ActionTier.BLOCKED, ActionPolicy.classifyActionName("disable_accessibility"))
        assertEquals(ActionTier.BLOCKED, ActionPolicy.classifyActionName("payment"))
    }
}
