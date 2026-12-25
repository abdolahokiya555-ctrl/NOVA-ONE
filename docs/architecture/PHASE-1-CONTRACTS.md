# NOVA engineering baseline — Phase 1

## Existing Android baseline inspected

- Application ID: `com.novaone.standalone`
- Namespace: `com.novaone.agent`
- Minimum SDK: 26; target SDK: 35; Java 17.
- Existing UI is a native Android Activity.
- Existing avatar surface is a WebView using local app assets and Three.js-style web rendering.
- Existing `NovaAccessibilityService` is declared in the manifest and references `@xml/accessibility_service_config`.
- Existing manifest already declares Internet, network-state, microphone, foreground-microphone-service, and notification permissions.

## Chosen architecture decisions

1. **3D renderer: local WebView + Three.js assets.** The repository already loads the avatar from `https://appassets.androidplatform.net/assets/nova_avatar.html` through `WebViewAssetLoader`. Keep rendering isolated behind an avatar-facing interface in a later phase. This avoids adding a second native rendering stack before the existing asset pipeline is audited.
2. **Speech recognition: Android SpeechRecognizer as the initial STT adapter.** It avoids introducing a mandatory paid API. Availability and offline support depend on the installed recognition provider and device language pack; NOVA must report unavailable/network errors rather than pretend otherwise.
3. **TTS: Android TextToSpeech as the initial output adapter.** It is already initialized in the Activity. Voice quality and installed voices are device-dependent.
4. **Decision/LLM: provider adapter, not a hard-coded promise.** A configured local model or explicitly configured remote provider may implement the decision interface later. No unlimited free cloud endpoint is assumed.
5. **Phone interaction: user-enabled AccessibilityService.** It must remain opt-in in Android Settings. Actions are limited to visible UI and Android accessibility APIs; protected screens and secure system surfaces may be inaccessible.
6. **Files: Storage Access Framework (SAF).** Use user-selected document/tree URIs and persistable URI grants. Do not request broad storage access for ordinary document workflows.
7. **Result semantics:** only verified outcomes are `SUCCEEDED`; incomplete verification is `PARTIAL`; errors are `FAILED`; missing runtime permission is `PERMISSION_REQUIRED`.

## Module boundaries

```
app/src/main/java/com/novaone/agent/
  core/state/       canonical lifecycle state + transition contract
  avatar/renderer/ renderer contract (introduced with renderer integration)
  voice/pipeline/  STT / decision / TTS contracts (phase 3)
  executor/        command envelope, ActionResult, executor contract
  device/accessibility/ AccessibilityService adapter (phase 2)
  ui/theme/        design tokens (phase 4)
app/src/main/res/
  xml/accessibility_service_config.xml
app/src/main/schemas/
  nova-command.schema.json
```

## Permission policy

- `RECORD_AUDIO`: runtime permission required before microphone capture.
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MICROPHONE`: only for a legitimate foreground microphone session; Android version and while-in-use restrictions still apply.
- `POST_NOTIFICATIONS`: runtime permission on Android 13+ when a notification is required.
- Accessibility: explicit user activation in Android Settings; declaration does not enable it.
- SAF: request access through the system picker; persist only grants returned by the picker.
- Internet: network operations must have bounded timeouts and explicit offline/error results.

## Phase 1 scope

This phase establishes contracts and documents the existing Android declarations. It does not claim that execution, speech, or avatar synchronization is implemented or verified. No APK/release build is produced in this phase.
