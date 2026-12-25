# NOVA-ONE

NOVA-ONE is an Android-first assistant built with Kotlin. The active development branch for the cloud voice milestone is `nova-cloud-voice`.

## Cloud AI milestone

- Optional Gemini 2.5 Flash cloud inference through the official Gemini generateContent REST endpoint.
- API key entry inside the app; key encrypted at rest using Android Keystore (AES-GCM).
- Cloud requests are sent only when the user submits a chat message. No microphone audio is uploaded by this cloud chat client.
- Agent-specific system instructions for General, Developer, Study, Planner, Writer, and Device roles.
- Clear errors for missing/invalid keys, HTTP failures, quota limits, and empty model responses.
- The original local Gemma/LiteRT-LM route remains available as a separate option.

### Connect Gemini

1. Create your own Gemini API key through Google's AI Studio.
2. Open NOVA-ONE and choose **ربط Gemini API**.
3. Paste the key and save it. The app encrypts it with Android Keystore; it is not committed to this repository.
4. Send a text message. When a key is configured, eligible chat messages are sent to Gemini.

Gemini API availability, model access, rate limits, and free-tier quotas depend on Google's current policies and account/region. There is no unlimited free API guarantee. Never publish your key or share it with anyone.

## Voice and wake-word status

- The current app still has the existing user-initiated speech-recognition button.
- The requested always-ready **NOVA** wake word is not implemented yet.
- A safe wake-word implementation must run a local keyword-spotting model on-device, then open a user-visible microphone foreground service. Only speech captured after the wake word should be sent for cloud transcription/response.
- Android 14+ restricts microphone foreground-service startup from the background. The app must be explicitly started while visible and show a persistent notification while listening.
- Do not interpret the RECORD_AUDIO permission as proof that continuous wake-word listening is already working.

## Existing local AI

The original Gemma 3 1B IT int4 LiteRT-LM model can still be downloaded separately (approximately 584 MB). It runs locally after installation and has conservative memory checks. This model is optional and is not required for Gemini cloud chat.

## Capability boundaries

- Agent roles are prompt configurations for one selected model, not separate independent AI models.
- Phone actions remain limited to explicit Android intents such as opening Wi-Fi settings, Bluetooth settings, general settings, and camera.
- The Accessibility Service is passive only. It does not tap, type, read passwords, or navigate through other apps.
- Conversation history stays in app storage. Cloud chat messages are sent to Google only when the user submits them and a Gemini key is configured.

## Build

The GitHub Actions workflow runs unit tests and creates a debug APK on pushes to `main` and `nova-cloud-voice`. It is not a signed production release.

1. Open the Actions tab.
2. Select **Android APK**.
3. Open the latest successful run.
4. Download the **NOVA-ONE-debug-apk** artifact.
