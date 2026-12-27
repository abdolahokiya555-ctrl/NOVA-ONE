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
| Voice pipeline | Android foreground microphone service with raw 20 ms PCM16 capture, bounded WebSocket transport, playback, transcripts and stop notification for Gemini Live, OpenAI Realtime, OpenRouter Realtime; MiniCPM local full-duplex PCM+screen-frame path |
| AI provider catalogue | Separate protocol adapters for OpenAI Responses, Google OpenAI-compatible, Gemini generateContent/Live, OpenRouter chat/Realtime, DeepSeek, Vercel, TrustedRouter, Ollama, MonstarX Studio, MiniCPM and custom OpenAI-compatible; actual model catalogue discovery; per-provider AES-GCM key slots in Android Keystore |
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
- API credentials are encrypted with Android Keystore AES-GCM. Provider credentials are separated by provider family; OpenAI and its Realtime profile share a key, as do OpenRouter and its Realtime profile. Existing v1 saved credentials are migrated only when the selected provider family matches.

## Multimodal and voice additions

- Replaced the text-only Gemma runtime with `litert-community/InternVL3_5-1B` (Apache-2.0, approximately 820 MB) using LiteRT-LM's documented `visionBackend` and `Content.ImageFile` path.
- The same local model now receives actual screenshot pixels during the Android agent's closed loop, in addition to Accessibility labels and OCR. Images are processed on-device and deleted after analysis.
- The original microphone button still provides repeated Arabic (Morocco) Android speech-recognition sessions. A separate LIVE button now launches a foreground microphone service and uses AudioRecord PCM16 20 ms capture, WebSocket streaming, bounded playback buffering and AudioTrack output.

## Multimodal, voice and provider implementation

- Replaced the text-only model with `litert-community/InternVL3_5-1B` (Apache-2.0, approximately 820 MB). The model accepts image pixels through LiteRT-LM `Content.ImageFile` and is used by the dynamic screen-observation loop. Screenshots remain local and are deleted after inference.
- The microphone button runs repeated Arabic (Morocco) Android speech-recognition sessions. This provides continuous turn-taking, not the upstream raw PCM/WebSocket live pipeline. Android's recognition service may process audio externally, as disclosed in the UI.
- Added explicit provider profiles for OpenAI Responses, OpenAI Realtime, Google OpenAI-compatible, Gemini generateContent, Gemini Live, OpenRouter chat and Realtime, DeepSeek, Vercel AI Gateway, TrustedRouter, Ollama, MonstarX Studio, MiniCPM and custom OpenAI-compatible services. Provider-specific model catalogue discovery filters for generation, audio, image and tool capability where the provider publishes those fields. Provider errors do not silently fall back. Device-control planning remains local.
- Gemini Live, OpenAI Realtime and OpenRouter Realtime have separate WebSocket setup/event adapters. Gemini Live streams PCM16 mono at 16 kHz; OpenAI/OpenRouter use PCM16 mono at 24 kHz. Output audio is played through Android AudioTrack.
- MiniCPM-o local transport probes its full-duplex session handshake, batches one second of 16 kHz PCM16, converts to float32, and submits a user-consented screenshot frame with each batch. It requires a compatible local MiniCPM server and an active Android MediaProjection session.
- A persistent foreground-service notification provides a stop control. The UI separately discloses remote-provider audio transfer versus local MiniCPM audio+screen transfer. No automatic recording file is created by the PCM transport.

## Current verification

The provider and live-audio changes include JVM tests for provider families, protocol separation, realtime mapping and the explicit Codex OAuth limitation. A fresh CI run and generated APK are still required before this branch is build-verified. No physical Android device test has been performed.

## Remaining work

1. Run and fix the latest Gradle unit tests and APK build.
2. Add Android screenshot review after every UI-changing action, including target/window change detection and safe pause/takeover.
3. Port remaining OpenSky desktop workflow definitions, approvals and workflow learning.
4. Finish ChatGPT/Codex OAuth (not an API-key integration), packaged Whisper server setup, and complete MiniCPM server lifecycle installation/management.
5. Add full visual streaming/screenshare orchestration to Gemini Live and equivalent provider-specific live image paths; current general LIVE transport is audio-only, while MiniCPM uses the local screen-frame path.
6. Add instrumentation tests and verify audio routing, interruption, thermal/memory use and permissions on physical Android devices.
7. Add device-specific diagnostics and signed release verification after CI and field tests.

## Platform and safety constraints

Android controls permissions. The app cannot silently grant Accessibility or MediaProjection, bypass secure surfaces, or operate inside other apps' private sandboxes. The user can stop the task runner or revoke Android permissions at any time. No model is allowed to execute shell commands or arbitrary code generated from a prompt.
