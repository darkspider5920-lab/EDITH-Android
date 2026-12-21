# E.D.I.T.H. v0.2 — Android source starter

**This ZIP is source code, not an installable APK.** It has not been compiled or tested on your OnePlus device.

## Included in this starter
- Native Android/Kotlin app shell.
- Android Text-to-Speech using en-IN locale. The actual voice gender depends on installed Android voices.
- Foreground microphone service using Android SpeechRecognizer and phrase matching for “Edith”.
- App launch shortcuts for YouTube, Instagram, WhatsApp and Chrome; web search.
- Accessibility-service foundation: capture text exposed by the active screen and swipe up/down for next/previous Reel or Short.
- PDF picker and first-page OCR using ML Kit.

## Not yet complete (important)
- The wake-word implementation is a SpeechRecognizer loop, **not** a low-power always-on hotword engine. It can drain battery, be interrupted by Android/OnePlus background limits and may not continuously listen.
- Reels/Shorts control is best-effort accessibility automation. App UI changes can break it; inaccessible captions/audio cannot be understood. This starter does not automate likes, saves, comments or shares.
- PDF support here is limited to opening a PDF and OCR of its first page. Full document text extraction, multi-page OCR, PDF creation, annotation/editing, merge/split and export are not implemented yet.
- There is no connected cloud AI backend yet. Never hard-code a private API key in an APK.
- Calls and messages should use Android's dialer/composer and require your confirmation.

## Build
Open this folder in Android Studio (JDK 17, Android SDK 35), sync Gradle, then Build > Build APK(s). Grant microphone permission and manually enable E.D.I.T.H. under Android Accessibility settings if you want screen gestures/text reading.

## Before daily use
Compile, test and fix any build/device issues first. Keep microphone and Accessibility access disabled unless you actively need those features. Android may show a persistent microphone notification.
