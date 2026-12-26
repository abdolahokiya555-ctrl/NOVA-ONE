# NOVA-ONE

NOVA-ONE is an Android-first assistant built with Kotlin. Development version: **0.3.1**.

## Main features

- Arabic-first native chat interface.
- Specialist roles: Auto, Device, Developer, Study, Planner, Writer, and General.
- Deterministic local command routing. Model-generated text is never treated as a phone command.
- Optional local generative AI using Google's LiteRT-LM Android runtime with Gemma 3 1B IT int4.
- Optional Google AI Studio connection using the Gemini Interactions API.
- Task-based Gemini model selection: `gemini-helium` for quick general tasks, `gemini-4-neon` for regular development work, and `gemini-4-carbon` for more complex development/planning requests.
- API-key encryption using Android Keystore (AES-GCM). The key is entered by the user inside the app and sent only in the `x-goog-api-key` request header.
- Floating NOVA command bubble over other apps, available after the user enables the Accessibility Service in Android settings.
- Cross-app commands for opening installed apps and system settings, tapping a visible item by its exact label, entering text into the currently focused non-password field, scrolling, swiping, and going back.
- In-app confirmation dialogs for tap and text-entry actions. The floating panel requires the user to press its Execute button before running an explicit command.
- Arabic speech commands through Android's speech recognizer directly from the floating panel, plus keyboard microphone dictation.
- Local conversation history using Preferences DataStore, limited to the latest 40 messages. Gemini keeps the latest 10 complete turns separately for each specialist agent; stateless model steps are stored on-device and resent with later requests.
- Text-to-speech where supported by the device.

## Choose an AI engine

### Google AI Studio / Gemini

1. Open NOVA-ONE.
2. Press **ربط Google AI Studio**.
3. Create a Gemini API key in Google AI Studio and enter it in the app.
4. The key is encrypted with AES-GCM using an Android Keystore key.
5. NOVA routes regular chat to Gemini models according to the selected specialist role and task complexity.

The Gemini connection uses the Interactions API endpoint:

`https://generativelanguage.googleapis.com/v1beta/interactions`

Requests send the API key in the `x-goog-api-key` header and set `store: false`. This app does not embed a developer-owned API key. Each user supplies their own key. Google AI Studio usage and model availability depend on the user's account, region, selected model, and current rate limits; a free tier is not an unlimited service. When Gemini is configured, ordinary chat prompts are sent to Google for cloud inference.

### Local Gemma model

1. Open NOVA-ONE and press **تحميل نموذج الذكاء الاصطناعي**.
2. Confirm the approximately 584 MB model download.
3. Wait for the model to initialize on the device.
4. When the local model is ready and no Gemini key is configured, normal chat generation can run on-device without a cloud inference API.

The model is downloaded once to app-specific storage. It is not packaged inside the APK. Model download requires internet. The runtime uses the CPU backend. Actual latency and memory use vary by phone.

The app currently applies a conservative initialization gate of at least 3 GB total RAM and about 1.8 GB available RAM. These are app safety thresholds, not a guarantee of speed or compatibility on every device. The 1B model is smaller than a large cloud model and can make mistakes.

Gemma models are subject to Google's Gemma Terms of Use and prohibited-use policy. Review those terms before downloading or using the model. Model source: https://huggingface.co/On-device/Gemma3-1B-IT-litert-lm

## Floating control across apps

1. Open NOVA-ONE and press **تفعيل التحكم داخل التطبيقات**.
2. Android opens Accessibility settings.
3. Enable **NOVA-ONE مساعد التحكم** manually.
4. A small **N** bubble appears above other apps.
5. Tap the bubble, enter a direct command and press **تنفيذ**, or tap **🎙** and speak an Arabic command.

Supported examples:

- `افتح يوتيوب`
- `افتح إعدادات الواي فاي`
- `اضغط على تسجيل الدخول`
- `اكتب في الحقل: مرحبا بك`
- `مرر لتحت`
- `مرر لفوق`
- `اسحب لليسار`
- `رجع للخلف`
- `افتح Free Fire` (matches an installed launcher app by its visible name)

The voice recognizer returns its selected Arabic transcript to the same local command router used by typed commands. The tap command targets a visible text label or content description and climbs to a clickable parent. Text-entry commands write only to the currently focused editable field. Password fields are rejected. Swipes use a central screen gesture. Some apps do not expose accessible text or editable controls, so not every interface element is addressable.

The service does not continuously inspect app content and does not record, upload, or retain screenshots or screen text. It reads the visible accessibility tree only for an explicit named-tap request. It does not send messages, place calls, purchase items, bypass account protections, or operate hidden interfaces. Disable the service from Android Accessibility settings at any time.

## Privacy and network behavior

- Local Gemma inference stays on-device after the model has been downloaded.
- When a Gemini key is configured, ordinary chat prompts are sent to Google's Gemini service for inference.
- The Gemini key is encrypted at rest using Android Keystore and is not placed in source code or request URLs.
- Gemini requests set `store: false`; the app stores the model's returned interaction steps locally for the latest 10 turns per agent and resends that history on future requests. Clearing the conversation also clears the saved Gemini steps. This request option does not replace Google's published service terms and account controls.
- Conversation history is stored locally in app storage.
- Voice recognition behavior depends on the speech provider configured on the device.
- Phone actions are parsed locally from explicit user commands and are kept separate from the model response.

## Build and download

GitHub Actions runs unit tests and creates a **debug APK** artifact. A debug APK is for testing and is not a signed production release.

1. Open the repository's **Actions** tab.
2. Select **Android APK**.
3. Open the latest successful run.
4. Download the **NOVA-ONE-debug-apk** artifact.

## Development notes

- Namespace: `com.novaone.agent`
- Standalone application ID: `com.novaone.agent.standalone`
- Minimum Android version: API 26
- Target Android version: API 35
- Java compatibility: 17
- The branch `nova-next-reliability` contains the current development work. The pull request to `main` remains separate until reviewed and merged.
