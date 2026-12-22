# E.D.I.T.H. Android — v0.3

Version 0.3 introduces the first dedicated personality layer and a refreshed dark, cyan-accented assistant interface.

## What's new
- Separate `PersonalityEngine` for greetings, response styling and playful fallback replies.
- Conversation-style message cards and a command input area.
- Version metadata updated to 0.3 / versionCode 3.
- Voice wake service continues to hand recognized `EDITH <command>` phrases to the main activity.
- Existing PDF workspace and accessibility service retained.

## Build
Open `edith-v0.2-build` in Android Studio and run the `app` configuration, or use `./gradlew assembleDebug` where an Android SDK is installed.

## Notes
- Android's installed text-to-speech engine supplies the voice. The app requests an Indian-English locale; the actual voice and gender depend on voices installed on the phone. No voice cloning is included.
- The personality engine currently styles local command responses. Conversational cloud AI is not yet connected in this milestone.
- The always-listening service requires microphone permission and Android foreground-service permission. Android may restrict microphone foreground services when started from the background.
- Accessibility interaction must be explicitly enabled by the user in Android Settings.
