# OpenSky Android port inside NOVA-ONE

## Source and license

This work studies and ports the public OpenSky project by Saad Kamal:
https://github.com/saadkamal/opensky

The upstream repository declares the MIT License. Any source copied or adapted from it must retain the original copyright and license notice. This branch does not modify the upstream repository.

## Porting strategy

OpenSky 0.9.18 is an Electron desktop application. Its desktop shell and native input drivers cannot be packaged as an Android APK. The port keeps the product concepts and portable orchestration logic while replacing the platform boundary with Android-native services.

| OpenSky desktop boundary | Android replacement |
| --- | --- |
| Electron main / renderer / preload IPC | Kotlin app process and narrow in-process interfaces |
| Windows, macOS and Linux pointer/keyboard drivers | User-enabled Android AccessibilityService |
| Desktop screenshot capture | Android MediaProjection after system consent |
| Desktop app launching | Android package launch intents |
| Desktop setup/permission prompts | Android runtime and system Settings permission flows |
| Desktop packaging | Gradle Android application and GitHub Actions APK build |

## Android safety and platform rules

- Accessibility is optional and must be enabled by the device owner in Android Settings.
- Screen capture must use Android's MediaProjection consent flow. No silent capture.
- No attempt is made to bypass Android permission dialogs, secure surfaces, lock screens, or app sandbox boundaries.
- Mutating UI actions require a visible NOVA-ONE flow to pass an explicit confirmation.
- Password fields are excluded from text entry.
- Ambiguous text targets are rejected rather than guessed.
- No screen text or accessibility event is silently uploaded to a model provider.

## Implemented in this branch

- Initial Android device bridge for launching an installed app.
- Detection and navigation to the Android Accessibility settings page.
- Explicitly confirmed exact-text click, focused non-password text entry, and forward scrolling.
- A passive AccessibilityService lifecycle. It does not autonomously execute commands.

## Not yet ported

This is the first implementation slice, not a claim that the whole OpenSky application has already been converted. Remaining work includes MediaProjection capture, task planner and action schema adaptation, model-provider abstraction, voice pipeline, persistent task state, cancellation/takeover, UI review screens, test coverage, and CI verification on the port branch.

## Verification

The Android module must pass Gradle compilation and unit tests before any APK is described as build-verified. A successful GitHub Actions artifact is the release gate.
