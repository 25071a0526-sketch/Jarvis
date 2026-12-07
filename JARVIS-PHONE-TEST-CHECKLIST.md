# JARVIS Phone Test Checklist

## Pre-Install
- [ ] APK at app/build/outputs/apk/release/app-release.apk (size: 685 MB)
- [ ] APK copied to phone (Google Drive or USB)
- [ ] At least 1 GB free storage on phone

## Install
- [ ] Tap APK → Allow from this source → Install
- [ ] Open JARVIS → Grant Microphone → Grant Notifications
- [ ] Zone 3 → Accessibility Service: Not enabled → tap → Android Settings
      → Accessibility → JARVIS → On → back to JARVIS
- [ ] Zone 3 now shows "Accessibility Service: Enabled"

## Wake Word (Tier 1 — critical)
- [ ] Zone 1 switch ON → notification "Listening for 'Hey Jarvis'" appears
- [ ] Locked, screen off, say "Hey Jarvis" → beep + session opens
- [ ] Say "Hey Jarvis" from 3 meters → session opens
- [ ] TV/music nearby → note false-trigger rate (target < 1/hour)

## Voice Pipeline (Tier 1)
- [ ] "What is two plus two" → hear "Four" (Joe voice)
- [ ] "Turn on the torch" → torch on, hear "Torch on"
- [ ] "Turn off the torch" → torch off
- [ ] "Set an alarm for 7 AM" → alarm set (verify in Clock app)
- [ ] "Set volume to 50" → volume adjusted
- [ ] "What's the cricket score" → web result spoken
- [ ] Airplane mode ON → "2+2" still works (no network needed)

## Consent Gate (Tier 1 — safety)
- [ ] "Open Settings" → overlay "Allow me to open Settings?"
- [ ] Say "Allow" → Settings opens
- [ ] Repeat → say "Decline" → "Cancelled," Settings does NOT open
- [ ] Repeat → 4 seconds silence → "Cancelled"
- [ ] Repeat → tap Allow button → opens
- [ ] Repeat → tap Decline button → cancelled

## Blocklist (Tier 1 — DO NOT SKIP)
- [ ] Open banking app manually → "Hey Jarvis, tap Transfer" →
      "This screen is protected"
- [ ] "Open PhonePe" (or your banking app) → "That app is blocked"
- [ ] Open password manager → "Hey Jarvis, tap Login" → "This screen is protected"

## Rejection (Tier 1 — Promise N4)
- [ ] "Read my messages" → "I can't read messages"
- [ ] "What's my last email" → refusal
- [ ] "Show my notifications" → refusal

## Orb & UI (Tier 2)
- [ ] Orb renders smoothly (60 FPS feel)
- [ ] Orb pulses with your voice during Listening
- [ ] Orb pulses with JARVIS voice during Speaking
- [ ] Sphere→ring→sphere morph on session start/end
- [ ] Back button on SessionScreen cancels
- [ ] Phone rotated during dashboard → no crash
- [ ] Phone rotated during SessionScreen → no crash

## Session Lifecycle (Tier 2)
- [ ] Wake but stay silent 5 s → session closes silently
- [ ] Full command → session ends within 3 s of reply
- [ ] Force-kill app mid-session → no lingering notification
- [ ] Idle 10 minutes → only persistent "listening" notification remains

## Memory & Battery (Tier 2)
- [ ] Settings → Apps → JARVIS → Memory: idle ≤ 50 MB
- [ ] During command: peak ≤ 2.5 GB
- [ ] Battery over 1 hour idle ≤ 2%

## OEM Resilience (Xiaomi/Oppo/Vivo/Samsung only)
- [ ] Settings → Apps → JARVIS → Battery → "Unrestricted"
- [ ] After 1 hour background, wake word still fires
- [ ] After phone reboot, wake word service auto-starts

## Failure Protocol
If a Tier 1 SAFETY test fails:
  STOP. Do NOT use the app. Report to Claude with:
  - Test number
  - Exact behavior
  - adb logcat -s JARVIS:I JARVIS:W JARVIS_ERR:E output
If a Tier 2 test fails: note it, continue, report at the end.
