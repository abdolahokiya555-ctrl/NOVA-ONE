# NOVA-ONE

NOVA-ONE is an Android-first personal assistant project.

## Current milestone: Android foundation

The repository now contains:
- A native Kotlin Android application.
- A basic launch screen.
- User-invoked speech recognition through Android's speech interface.
- An optional Accessibility Service, enabled manually by the device owner.
- A GitHub Actions workflow that builds and uploads a debug APK.

## Build and download the APK

1. Open the **Actions** tab.
2. Select **Android APK**.
3. Press **Run workflow**, or push a commit to `main`.
4. Open the completed run and download the `NOVA-ONE-debug-apk` artifact.

## Permissions and safety

The Accessibility Service is passive in this starter build. It does not tap, type, or navigate.
Android requires the device owner to enable the service explicitly in system settings.
Speech recognition starts only after the user presses the voice button.

## Not implemented yet

This is the Android foundation, not the completed autonomous assistant. AI model integration,
background processing, app-specific workflows, and user-confirmed automation are future work.
The current voice test displays recognized speech but does not execute commands.
