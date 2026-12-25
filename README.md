# NOVA-ONE

NOVA-ONE is an Android-first assistant built with Kotlin. The active development branch for the cloud voice milestone is `nova-cloud-voice`.

## Cloud AI milestone

- Optional Gemini 2.5 Flash cloud inference through the official Gemini generateContent REST endpoint.
- API key entry inside the app; key encrypted at rest using Android Keystore (AES-GCM).
- Cloud requests are sent only when the user submits a chat message. No microphone audio is uploaded by this cloud chat client.
- Agent-specific system instructions for General, Developer, Study, Planner, Writer, and Device roles.
- Optional multi-turn context: off by default. If explicitly enabled in cloud settings, only the latest eight chat entries are included with the current request.
- Clear errors for missing/invalid keys, HTTP failures, quota limits, and empty model responses.
- If a cloud request fails and the local Gemma model is already active, NOVA automatically retries the same request locally. If both providers fail, the app reports both errors.
- The original local Gemma/LiteRT-LM route remains available as a separate option.

### Connect Gemini

1. Create your own Gemini API key through Google's AI Studio.
2. Open NOVA-ONE and choose **ربط Gemini API**.
3. Paste the key and save it. The app encrypts it with Android Keystore; it is not committed to this repository.
4. Send a text message. When a key is configured, eligible chat messages are sent to Gemini.

Gemini API availability, model access, rate limits, and free-tier quotas depend on Google's current policies and account/region. There is no unlimited free API guarantee. Never publish your key or share it with anyone.

## Voice and wake-word status

- The current app still has the existing user-initiated speech-recognition button.
- A user-controlled **NOVA** wake-word foreground service is implemented using sherpa-onnx keyword spotting.
- The English GigaSpeech keyword model is downloaded once (about 19 MB compressed) and performs wake-word detection locally. Microphone samples are not sent to Gemini during standby.
- After detecting NOVA, the listener pauses and the app attempts Android on-device speech recognition for the spoken command. Only the resulting text is sent to Gemini when cloud AI is configured; raw wake-word or command audio is not sent by the Gemini client.
- On-device speech recognition and the Arabic (Morocco) language pack must be supported by the phone. If unavailable, automatic voice command capture will not work and the user can use the existing manual microphone control.
- Android 14+ restricts microphone foreground-service startup from the background. The user must enable listening while NOVA is visible; a persistent notification provides a stop action.
- While wake-word mode is enabled, the microphone is necessarily active for local keyword detection. When wake-word mode is off, NOVA does not keep the microphone open.

## Existing local AI

The original Gemma 3 1B IT int4 LiteRT-LM model can still be downloaded separately (approximately 584 MB). It runs locally after installation and has conservative memory checks. This model is optional and is not required for Gemini cloud chat.

## Capability boundaries

- Agent roles are prompt configurations for one selected model, not separate independent AI models.
- Phone actions remain limited to explicit Android intents such as opening Wi-Fi settings, Bluetooth settings, general settings, and camera. Every supported action now displays a confirmation dialog before Android is opened; cancelling leaves the device unchanged.
- The Accessibility Service is passive only. It does not tap, type, read passwords, or navigate through other apps.
- Conversation history stays in app storage by default. Cloud requests send only the current message unless the user explicitly enables **share last 8 messages** in the Gemini settings. The setting is off by default and can be switched off again at any time.

## Build

The GitHub Actions workflow runs unit tests and creates a debug APK on pushes to `main` and `nova-cloud-voice`. It is not a signed production release.

1. Open the Actions tab.
2. Select **Android APK**.
3. Open the latest successful run.
4. Download the **NOVA-ONE-debug-apk** artifact.
