# NOVA-ONE

NOVA-ONE is an Android-first assistant built with Kotlin. Current milestone: **0.3.0**.

## Included in 0.3.0

- Arabic-first native Android chat UI.
- Agent selector: Auto, Device, Developer, Study, Planner, Writer, and General.
- Deterministic offline routing for explicitly supported phone actions.
- Optional on-device generative AI using Google's LiteRT-LM Android runtime.
- Gemma 3 1B IT, int4 LiteRT-LM model, downloaded separately (approximately 584 MB).
- CPU inference backend for broad Android compatibility; no cloud inference API is used.
- User-controlled model download with progress, app-specific storage, and minimum-memory checks.
- Local conversation history using Preferences DataStore, limited to the latest 40 messages.
- User-invoked Arabic speech recognition and text-to-speech where supported by the device.

## Enable the local AI model

1. Install the debug APK.
2. Open NOVA-ONE and press **تحميل نموذج الذكاء الاصطناعي**.
3. Confirm the approximately 584 MB download. Wi-Fi is recommended.
4. Wait for model initialization. The first load can take several seconds.
5. Once activated, normal chat generation runs on the device and does not require an API or internet connection.

The model is stored in app-specific storage, not inside the APK. Removing the app may remove the downloaded model. The model download requires internet once; inference after download is local.

### Hardware and performance

The app applies a conservative runtime gate: at least 4 GB total RAM and 1.2 GB currently available RAM before model initialization. These are app safety thresholds, not a guarantee of speed or compatibility on every device. The published LiteRT-LM Gemma 3 1B int4 benchmark reports about 1,009 MB CPU RSS on a Samsung S24 Ultra; performance on other phones will differ.

The selected model is Gemma 3 1B IT in int4 format. Gemma models are subject to Google's Gemma Terms of Use and prohibited-use policy. Review those terms before downloading or using the model. Model source: https://huggingface.co/On-device/Gemma3-1B-IT-litert-lm

## Capability boundaries

- The language model can generate answers locally, but a small 1B model is not equivalent to a large cloud assistant and can make mistakes.
- Agent labels provide task-specific instructions to the same local model; they are not seven independent AI models.
- Phone actions remain limited to explicit Android intents such as opening Wi-Fi settings, Bluetooth settings, general settings, and camera.
- The Accessibility Service is passive only. It does not tap, type, read passwords, or navigate through other apps. Android requires the device owner to enable Accessibility manually.
- Voice recognition uses the Android speech-recognition provider. Whether speech processing is offline depends on the provider configured on the device.
- Conversation history stays in app storage. The model runtime does not send prompts to a remote inference service.

## Build

The GitHub Actions workflow runs unit tests and creates a debug APK. It is not a signed production release.

1. Open the Actions tab.
2. Select **Android APK**.
3. Open the latest successful run.
4. Download the **NOVA-ONE-debug-apk** artifact.
