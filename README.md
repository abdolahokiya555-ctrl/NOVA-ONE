# NOVA-ONE

NOVA-ONE is an Android-first assistant prototype built with Kotlin. The current milestone is **0.2.0**.

## Included in 0.2.0

- Native Android chat interface with Arabic-first layout.
- Agent selector: Auto, Device, Developer, Study, Planner, Writer, and General.
- Offline intent routing to deterministic local skills.
- User-invoked speech recognition using Android's speech interface and Arabic (Morocco) locale.
- Arabic text-to-speech when the device TTS engine supports it.
- Local conversation history using Preferences DataStore, limited to the latest 40 messages.
- A user-confirmed clear-history action.
- Limited user-invoked intents for Wi-Fi settings, Bluetooth settings, general settings, and camera.
- GitHub Actions workflow that builds and uploads a debug APK.

## Important capability boundaries

This release does **not** contain a generative language model. Agent names represent local skill handlers and routing logic, not separate autonomous AI models. Unknown requests are identified honestly instead of being answered with fabricated information.

The Accessibility Service is passive only. It does not tap, type, read passwords, or navigate through other apps. Android requires the device owner to enable Accessibility manually. Voice recognition starts only after the user presses the microphone button and uses the Android speech-recognition provider.

Conversation history is stored locally by the app and is not uploaded by this project. Speech recognition availability and whether speech is processed locally depend on the Android recognition service configured on the device.

## Build

1. Open the **Actions** tab.
2. Select **Android APK**.
3. Open the latest successful run.
4. Download the `NOVA-ONE-debug-apk` artifact.

This workflow creates a **debug APK**, not a production release APK.

## Next engineering milestones

1. Add automated tests for agent routing and command parsing.
2. Add a tested on-device language model behind a provider interface, with model download, storage, RAM, and offline behavior made explicit.
3. Add user-confirmed automation flows that respect Android permission boundaries.
4. Add a release build, signing configuration, and device testing.
