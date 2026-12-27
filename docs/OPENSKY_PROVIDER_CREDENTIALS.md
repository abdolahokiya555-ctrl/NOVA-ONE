# OpenSky provider credentials in NOVA-ONE Android

Reference: OpenSky v0.9.18, `app/providers.js`.

## Important distinction

The upstream OpenSky source contains credential **environment-variable names**, not real API-key values. It does not publish reusable OpenAI, Google, OpenRouter, DeepSeek, Vercel, or TrustedRouter secrets. NOVA-ONE must never copy guessed, leaked, or placeholder values into source code or an APK.

On Android, enter the real key issued to the account owner in Provider Settings. NOVA-ONE encrypts it with AES-GCM using Android Keystore. The value is not committed to this repository or compiled into the APK.

## Upstream variable mapping

| OpenSky provider profile | Environment variable in OpenSky | Android profile |
| --- | --- | --- |
| OpenAI Responses | `OPENAI_API_KEY` | OpenAI |
| OpenAI Realtime | `OPENAI_API_KEY` | OpenAI Realtime |
| Google OpenAI-compatible | `GEMINI_API_KEY` | Google |
| Gemini Live | `GEMINI_API_KEY` | Gemini Live |
| Gemini generateContent | `GEMINI_API_KEY` | Gemini Chat |
| OpenRouter Chat | `OPENROUTER_API_KEY` | OpenRouter |
| OpenRouter Realtime | `OPENROUTER_API_KEY` | OpenRouter Realtime |
| DeepSeek | `DEEPSEEK_API_KEY` | DeepSeek |
| Vercel AI Gateway | `AI_GATEWAY_API_KEY` | Vercel |
| TrustedRouter | `TRUSTEDROUTER_API_KEY` | TrustedRouter |
| Custom OpenAI-compatible | `OPENSKY_CUSTOM_API_KEY` plus `OPENSKY_CUSTOM_BASE_URL` | Custom |

Profiles that share one upstream variable also share the stored credential family in Android. Model and base-URL selections are saved separately for every profile.

## Local providers and sign-in

- On-device InternVL, Ollama, MonstarX Studio, and MiniCPM do not use a cloud API key.
- ChatGPT/Codex in upstream OpenSky is an OAuth/account sign-in flow, not an API-key provider. The desktop implementation invokes Codex app-server/CLI components; this Android branch does not claim that OAuth flow has been ported.
- Desktop environment variables are not automatically injected into an Android app process. The Android UI shows the exact upstream variable name for reference, while the user supplies the value securely at runtime.

## Verification

The model-catalogue discovery action performs a live authenticated request using the selected profile's typed or already-saved key. A successful catalogue response confirms that the endpoint and credential can reach that catalogue; it does not guarantee all model capabilities or realtime access. Physical-device and real-account verification remain separate tests.
