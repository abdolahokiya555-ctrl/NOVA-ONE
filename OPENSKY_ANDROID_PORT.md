# OpenSky Android port in NOVA-ONE

## Upstream and license

Upstream project: https://github.com/saadkamal/opensky  
Upstream version inspected: 0.9.18  
Upstream license: MIT. The original notice is retained at `licenses/OPENSKY-MIT-LICENSE.txt`.

This branch is a staged Android port inside NOVA-ONE. It is not a complete mirror or a completed conversion of all 677 upstream repository files, and it does not change the upstream repository.

## Desktop-to-Android replacement map

| OpenSky subsystem | Android implementation / current status |
| --- | --- |
| Electron main/renderer/preload | Native Kotlin Activity and Android service boundary; full UI parity not done |
| Desktop app launch | `InstalledAppCatalog` and `AndroidDeviceBridge` |
| Desktop pointer and keyboard drivers | User-enabled `NovaAccessibilityService`; exact visible text, focused non-password text and scroll only |
| Desktop screenshot capture | `ScreenCaptureService` using MediaProjection; requires Android system consent and foreground notification |
| Desktop command parsing | `AndroidCommandRouter` and `AndroidTaskPlanner`; Arabic/English deterministic commands |
| Desktop workflows | `AndroidDeviceTaskRunner`; sequential launch/click/type/scroll/wait/expect steps, cancellation and active-app checks |
| OpenSky review/guard layer | Initial Android target uniqueness, explicit plan confirmation, active-package checks and no automatic retries; full visual before/after verification still missing |
| Voice pipeline | Android continuous speech-recognition sessions with explicit mic permission and user-visible start/stop; raw OpenSky 20 ms PCM/live-provider transport remains unported |
| AI provider catalogue | Explicit provider selector for on-device, OpenAI, Gemini, OpenRouter, DeepSeek, Vercel AI Gateway, Ollama and custom OpenAI-compatible endpoints; Android Keystore AES-GCM credential storage; OpenAI-compatible and Gemini request adapters |
| Local vision and screenshot understanding | InternVL 3.5 1B receives screenshot pixels through LiteRT-LM `Content.ImageFile`; Accessibility and OCR remain complementary signals |
| Workflow learning and persistent templates | Not ported |
| Desktop update, menu, overlay and headless CLI | Not applicable as-is; Android-native equivalents not yet implemented |

## Implemented in this branch

- Android app launch discovery for apps with launcher activities.
- Chat commands to launch an installed app after explicit confirmation.
- Accessibility service registration and settings entry point.
- Exact visible text matching across text, content description and hint text, with ambiguous matches rejected.
- Package guard: after launching an app, subsequent UI steps are rejected if the active window belongs to a different package.
- Focused text entry rejects password fields.
- Sequential command parser supports open app, click exact text, type text, scroll, wait, wait-for-text and expect-text steps in Arabic and English.
- A visible plan review before execution and an execution stop control.
- User-consented MediaProjection foreground service. Captures are saved in app-private cache; no automatic upload.
- CI workflow for Gradle unit tests and debug APK packaging.
- Upstream MIT license notice retained.

## Provider, multimodal and voice additions

- Added explicit provider selection and model/base URL fields. Local inference is the default; external providers are opt-in and failures do not silently fall back.
- API credentials are encrypted with an Android Keystore AES-GCM key. OpenAI-compatible chat-completions and Google Gemini generateContent adapters are implemented. The UI also exposes Ollama and custom compatible endpoints.

## Multimodal and voice additions

- Replaced the text-only Gemma runtime with `litert-community/InternVL3_5-1B` (Apache-2.0, approximately 820 MB) using LiteRT-LM's documented `visionBackend` and `Content.ImageFile` path.
- The same local model now receives actual screenshot pixels during the Android agent's closed loop, in addition to Accessibility labels and OCR. Images are processed on-device and deleted after analysis.
- The microphone button now toggles repeated Arabic (Morocco) Android speech-recognition sessions; microphone permission is requested at runtime and the UI discloses that Android's recognition service may process audio externally. This is continuous turn-taking, not OpenSky's raw PCM live audio transport.

## Multimodal, voice and provider implementation

- Replaced the text-only model with `litert-community/InternVL3_5-1B` (Apache-2.0, approximately 820 MB). The model accepts image pixels through LiteRT-LM `Content.ImageFile` and is used by the dynamic screen-observation loop. Screenshots remain local and are deleted after inference.
- The microphone button runs repeated Arabic (Morocco) Android speech-recognition sessions. This provides continuous turn-taking, not the upstream raw PCM/WebSocket live pipeline. Android's recognition service may process audio externally, as disclosed in the UI.
- Added explicit provider selection for on-device, OpenAI, Gemini, OpenRouter, DeepSeek, Vercel AI Gateway, Ollama and custom OpenAI-compatible services. API keys are encrypted using Android Keystore AES-GCM. Provider errors do not silently fall back. Device-control planning remains local.

## Current verification

A previous CI run for commit `e0f614fb4cc78d27a62fa4804d92e6e13a685c3d` completed successfully, including unit tests and debug APK build. That run predates the latest workflow, accessibility and screen-capture changes. The latest commit must pass CI before it can be called build-verified.

## Remaining work

1. Run and fix the latest Gradle unit tests and APK build.
2. Add Android screenshot review after every UI-changing action, including target/window change detection and safe pause/takeover.
3. Port OpenSky workflow definitions, validation, saved workflows and workflow learning.
4. Port the provider abstraction, connection settings, encrypted credential storage and supported model adapters without silent provider fallback.
5. Port the local vision pipeline and connect user-approved screen frames to it.
6. Port streaming voice capture and speech orchestration with explicit disclosure of any cloud transfer.
7. Build native Android setup, settings, review, history, diagnostics and accessibility permission screens.
8. Add instrumentation tests and verify on physical Android devices with different API levels.
9. Produce and inspect a signed release APK only after CI and device tests pass.

## Platform and safety constraints

Android controls permissions. The app cannot silently grant Accessibility or MediaProjection, bypass secure surfaces, or operate inside other apps' private sandboxes. The user can stop the task runner or revoke Android permissions at any time. No model is allowed to execute shell commands or arbitrary code generated from a prompt.
