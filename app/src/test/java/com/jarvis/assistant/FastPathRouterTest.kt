package com.jarvis.assistant

import com.jarvis.assistant.engine.DeterministicFastPathRouter
import com.jarvis.assistant.engine.NavTarget
import com.jarvis.assistant.engine.SwipeDirection
import com.jarvis.assistant.engine.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastPathRouterTest {
    private val router = DeterministicFastPathRouter()

    @Test
    fun routesOver150UtterancesDeterministicallyWithoutLlm() {
        val cases = listOf(
            // Navigation & Global (21)
            "go back" to ToolCall.Navigate(NavTarget.BACK),
            "back" to ToolCall.Navigate(NavTarget.BACK),
            "navigate back" to ToolCall.Navigate(NavTarget.BACK),
            "wapas jao" to ToolCall.Navigate(NavTarget.BACK),
            "peeche jao" to ToolCall.Navigate(NavTarget.BACK),
            "go home" to ToolCall.Navigate(NavTarget.HOME),
            "home screen" to ToolCall.Navigate(NavTarget.HOME),
            "home" to ToolCall.Navigate(NavTarget.HOME),
            "home jao" to ToolCall.Navigate(NavTarget.HOME),
            "recents" to ToolCall.Navigate(NavTarget.RECENTS),
            "recent apps" to ToolCall.Navigate(NavTarget.RECENTS),
            "open recents" to ToolCall.Navigate(NavTarget.RECENTS),
            "recent dikhao" to ToolCall.Navigate(NavTarget.RECENTS),
            "open notifications" to ToolCall.Navigate(NavTarget.NOTIFICATIONS),
            "show notifications" to ToolCall.Navigate(NavTarget.NOTIFICATIONS),
            "quick settings" to ToolCall.Navigate(NavTarget.QUICK_SETTINGS),
            "take a screenshot" to ToolCall.Navigate(NavTarget.SCREENSHOT),
            "screenshot" to ToolCall.Navigate(NavTarget.SCREENSHOT),
            "screenshot lo" to ToolCall.Navigate(NavTarget.SCREENSHOT),
            "lock screen" to ToolCall.Navigate(NavTarget.LOCK_SCREEN),
            "screen lock karo" to ToolCall.Navigate(NavTarget.LOCK_SCREEN),

            // Read screen (5)
            "what's on my screen" to ToolCall.ReadScreen,
            "read the screen" to ToolCall.ReadScreen,
            "describe my screen" to ToolCall.ReadScreen,
            "kya hai screen pe" to ToolCall.ReadScreen,
            "screen padho" to ToolCall.ReadScreen,

            // Call answer / end (6)
            "answer call" to ToolCall.AnswerCall,
            "pick up the call" to ToolCall.AnswerCall,
            "phone uthao" to ToolCall.AnswerCall,
            "end call" to ToolCall.EndCall,
            "hang up" to ToolCall.EndCall,
            "call kato" to ToolCall.EndCall,

            // Torch (8)
            "turn on the torch" to ToolCall.SetTorch(true),
            "turn on flashlight" to ToolCall.SetTorch(true),
            "torch on" to ToolCall.SetTorch(true),
            "torch chalu karo" to ToolCall.SetTorch(true),
            "turn off the torch" to ToolCall.SetTorch(false),
            "turn off flashlight" to ToolCall.SetTorch(false),
            "torch off" to ToolCall.SetTorch(false),
            "torch band karo" to ToolCall.SetTorch(false),

            // Ringer & DND (9)
            "turn on do not disturb" to ToolCall.SetRinger("dnd_on"),
            "dnd on" to ToolCall.SetRinger("dnd_on"),
            "turn off do not disturb" to ToolCall.SetRinger("dnd_off"),
            "dnd off" to ToolCall.SetRinger("dnd_off"),
            "vibrate mode" to ToolCall.SetRinger("vibrate"),
            "put phone on vibrate" to ToolCall.SetRinger("vibrate"),
            "silent mode" to ToolCall.SetRinger("silent"),
            "normal mode" to ToolCall.SetRinger("normal"),
            "sound on" to ToolCall.SetRinger("normal"),

            // Media (10)
            "pause music" to ToolCall.MediaControl("pause"),
            "pause" to ToolCall.MediaControl("pause"),
            "gana roko" to ToolCall.MediaControl("pause"),
            "play music" to ToolCall.MediaControl("play"),
            "resume music" to ToolCall.MediaControl("play"),
            "gana chalao" to ToolCall.MediaControl("play"),
            "next song" to ToolCall.MediaControl("next"),
            "agla gana" to ToolCall.MediaControl("next"),
            "previous song" to ToolCall.MediaControl("previous"),
            "pichla gana" to ToolCall.MediaControl("previous"),

            // Device info (8)
            "what is the battery" to ToolCall.DeviceInfo("battery"),
            "battery kitni hai" to ToolCall.DeviceInfo("battery"),
            "check storage" to ToolCall.DeviceInfo("storage"),
            "free space" to ToolCall.DeviceInfo("storage"),
            "what time is it" to ToolCall.DeviceInfo("time"),
            "time kya hua" to ToolCall.DeviceInfo("time"),
            "what is today's date" to ToolCall.DeviceInfo("date"),
            "date kya hai" to ToolCall.DeviceInfo("date"),

            // Volume & Brightness (16)
            "set volume to 50" to ToolCall.SetVolume(50),
            "set volume to fifty" to ToolCall.SetVolume(50),
            "volume max" to ToolCall.SetVolume(100),
            "volume mute" to ToolCall.SetVolume(0),
            "volume half" to ToolCall.SetVolume(50),
            "awaaz badhao" to ToolCall.SetVolume(80),
            "awaaz kam karo" to ToolCall.SetVolume(30),
            "set ring volume to 70" to ToolCall.SetVolume(70, "ring"),
            "set alarm volume to 90" to ToolCall.SetVolume(90, "alarm"),
            "set brightness to 80" to ToolCall.SetBrightness(80),
            "brightness max" to ToolCall.SetBrightness(100),
            "brightness half" to ToolCall.SetBrightness(50),
            "brightness low" to ToolCall.SetBrightness(20),
            "brightness up" to ToolCall.SetBrightness(80),
            "roshni badhao" to ToolCall.SetBrightness(80),
            "brightness 40" to ToolCall.SetBrightness(40),

            // Alarms & Timers (10)
            "set an alarm for 7 am" to ToolCall.SetAlarm(7, 0, "Alarm"),
            "set alarm 6:30 pm" to ToolCall.SetAlarm(18, 30, "Alarm"),
            "wake me up at 8 am" to ToolCall.SetAlarm(8, 0, "Alarm"),
            "alarm lagao 7 baje" to ToolCall.SetAlarm(7, 0, "Alarm"),
            "cancel alarm" to ToolCall.CancelAlarm(""),
            "dismiss alarm" to ToolCall.CancelAlarm(""),
            "set timer for 5 minutes" to ToolCall.SetTimer(300, ""),
            "set timer for ten seconds" to ToolCall.SetTimer(10, ""),
            "set timer for 1 hour" to ToolCall.SetTimer(3600, ""),
            "set a timer 30 sec" to ToolCall.SetTimer(30, ""),

            // Swipes (8)
            "scroll down" to ToolCall.Swipe(SwipeDirection.UP),
            "swipe up" to ToolCall.Swipe(SwipeDirection.UP),
            "neeche scroll karo" to ToolCall.Swipe(SwipeDirection.UP),
            "scroll up" to ToolCall.Swipe(SwipeDirection.DOWN),
            "swipe down" to ToolCall.Swipe(SwipeDirection.DOWN),
            "upar scroll karo" to ToolCall.Swipe(SwipeDirection.DOWN),
            "swipe left" to ToolCall.Swipe(SwipeDirection.LEFT),
            "swipe right" to ToolCall.Swipe(SwipeDirection.RIGHT),

            // Connectivity & Settings (11)
            "open wifi settings" to ToolCall.OpenSettings("wifi"),
            "open bluetooth settings" to ToolCall.OpenSettings("bluetooth"),
            "open display settings" to ToolCall.OpenSettings("display"),
            "open battery settings" to ToolCall.OpenSettings("battery"),
            "open accessibility settings" to ToolCall.OpenSettings("accessibility"),
            "turn on wifi" to ToolCall.ToggleConnectivity("wifi", true),
            "turn off wifi" to ToolCall.ToggleConnectivity("wifi", false),
            "turn on bluetooth" to ToolCall.ToggleConnectivity("bluetooth", true),
            "turn off bluetooth" to ToolCall.ToggleConnectivity("bluetooth", false),
            "enable airplane mode" to ToolCall.ToggleConnectivity("airplane", true),
            "disable airplane mode" to ToolCall.ToggleConnectivity("airplane", false),

            // Calls, SMS, WhatsApp (14)
            "call Ravi" to ToolCall.CallContact("Ravi"),
            "phone Mom" to ToolCall.CallContact("Mom"),
            "Ravi ko call karo" to ToolCall.CallContact("Ravi"),
            "Dad ko phone lagao" to ToolCall.CallContact("Dad"),
            "dial 9876543210" to ToolCall.DialNumber("9876543210"),
            "call 9876543210" to ToolCall.DialNumber("9876543210"),
            "send sms to Ravi saying I am on my way" to ToolCall.SendSms("Ravi", "I am on my way"),
            "text Mom saying reached safely" to ToolCall.SendSms("Mom", "reached safely"),
            "message Dad that call me" to ToolCall.SendSms("Dad", "call me"),
            "send whatsapp to Ravi saying hello" to ToolCall.WhatsAppMessage("Ravi", "hello"),
            "whatsapp message to Priya that meeting at 5" to ToolCall.WhatsAppMessage("Priya", "meeting at 5"),
            "whatsapp bhejo Ravi ko on my way" to ToolCall.WhatsAppMessage("Ravi", "on my way"),
            "whatsapp call Ravi" to ToolCall.WhatsAppCall("Ravi"),
            "whatsapp call Mom" to ToolCall.WhatsAppCall("Mom"),

            // Files (8)
            "create file notes.txt with buy milk" to ToolCall.FileOp("create_file", "notes.txt", "buy milk", "", "txt"),
            "create pdf report.pdf with summary" to ToolCall.FileOp("create_file", "report.pdf", "summary", "", "pdf"),
            "create folder Work" to ToolCall.FileOp("create_folder", "Work"),
            "delete file notes.txt" to ToolCall.FileOp("delete", "notes.txt"),
            "rename notes.txt to plan.txt" to ToolCall.FileOp("rename", "notes.txt", "", "plan.txt"),
            "list files" to ToolCall.FileOp("list"),
            "show my files" to ToolCall.FileOp("list"),
            "list documents" to ToolCall.FileOp("list"),

            // Tap / Type / Clear / Enter / Open App (18)
            "tap Submit" to ToolCall.TapText("Submit"),
            "click Next" to ToolCall.TapText("Next"),
            "press Allow" to ToolCall.TapText("Allow"),
            "type hello world" to ToolCall.TypeText("hello world"),
            "enter my name" to ToolCall.TypeText("my name"),
            "clear text" to ToolCall.ClearText,
            "clear field" to ToolCall.ClearText,
            "press enter" to ToolCall.PressEnter,
            "submit" to ToolCall.PressEnter,
            "open Chrome" to ToolCall.OpenApp("Chrome"),
            "launch YouTube" to ToolCall.OpenApp("YouTube"),
            "start Calculator" to ToolCall.OpenApp("Calculator"),
            "open Settings" to ToolCall.OpenApp("Settings"),
            "open WhatsApp" to ToolCall.OpenApp("WhatsApp"),
            "Chrome kholo" to ToolCall.OpenApp("Chrome"),
            "YouTube open karo" to ToolCall.OpenApp("YouTube"),
            "what is the weather today" to ToolCall.Speak("I'm offline, so I can't check live information."),
            "search online for cricket score" to ToolCall.Speak("I'm offline, so I can't check live information.")
        )

        assertTrue("Expected at least 150 test utterances, got ${cases.size}", cases.size >= 150)

        var matched = 0
        for ((utterance, expected) in cases) {
            val actual = router.route(utterance)
            assertNotNull("Expected deterministic route for '$utterance'", actual)
            assertEquals("Mismatch for '$utterance'", expected, actual)
            matched++
        }
        val ratio = matched.toDouble() / cases.size.toDouble()
        assertTrue("Expected >= 85% deterministic coverage, got $ratio", ratio >= 0.85)
    }
}
