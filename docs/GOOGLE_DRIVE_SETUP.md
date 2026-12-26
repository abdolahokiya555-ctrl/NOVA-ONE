# Google Drive storage setup for NOVA-ONE

NOVA-ONE uses the Google Drive REST API v3 through the Android Google Identity authorization flow.

## What this integration does

- Creates or reuses a folder named `NOVA-ONE` in the signed-in user's My Drive.
- Uploads a user-requested conversation backup into that folder.
- Lists files created in that folder, downloads a selected file, and permanently deletes a selected file after an in-app confirmation.
- Uses the limited OAuth scope `https://www.googleapis.com/auth/drive.file`; it does not request unrestricted access to the whole Drive.

The integration is storage only. Google Drive does not provide CPU, RAM, a Python runtime, or model inference. Current NOVA inference remains on-device through LiteRT-LM or uses the separately configured Google AI Studio provider. Remote execution requires a compute service, not a Drive folder.

## Required Google Cloud configuration

1. Create or select a Google Cloud project.
2. Enable **Google Drive API** for that project.
3. Configure the OAuth consent screen and add the Google account used for testing as a test user while the application remains in testing.
4. Create an **OAuth client ID** of type **Android**.
5. Set the Android package name to `com.novaone.agent.standalone`.
6. Enter the SHA-1 signing-certificate fingerprint that matches the APK installed on the phone. Debug and release signatures are different; register each fingerprint that you actually use.
7. Install the APK signed with that matching certificate, open NOVA-ONE, and select **ربط Google Drive للتخزين**. Review and approve the requested Drive file access.

No OAuth client secret or access token should be hard-coded in the application or committed to this repository. Access tokens are obtained through Google Identity Services and are not written to app preferences.

## Deletion and privacy behavior

- NOVA-ONE does not upload the conversation history automatically. The user must select the backup action and confirm it.
- Files can only be listed, downloaded, or deleted through the app's NOVA-ONE folder.
- Deletion is permanent and therefore requires a second confirmation that names the selected file.
- Finishing a task never triggers Drive deletion.
- The app does not upload Accessibility screen content or silently back up other apps' data.

## Operational limits

Drive storage depends on the signed-in account's available quota, network access, Google API availability, and OAuth configuration. Large uploads use the Drive resumable-upload endpoint. A successful Android build does not prove that OAuth credentials or Drive API settings have been configured; perform a real-device connection and upload/download/delete verification after setup.
