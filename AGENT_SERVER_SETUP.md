# NOVA-ONE cloud task engines

The Android app is a client. It does not bundle browser automation or a coding agent inside the APK. It connects to a secured, self-hosted LangGraph Server over HTTPS.

## Android connection contract

Configure these values in **محرك تنفيذ المهام السحابي**:

- Server URL: the HTTPS origin of the LangGraph deployment.
- Assistant ID: the graph assistant ID (default: `agent`).
- Bearer token: the deployment authentication token. NOVA encrypts this value with Android Keystore.

The app checks `GET /ok`, creates a conversation with `POST /threads`, then submits tasks to `POST /threads/{thread_id}/runs/wait`. The request contains an assistant ID and a user message. This is the LangGraph Server run/wait API shape. See the official SDK reference: https://reference.langchain.com/python/langgraph-sdk/_async/runs/RunsClient/wait

## Server-side engines

Attach tools to the LangGraph assistant on the server:

1. **LangGraph** coordinates planning, state, retries, and tool selection.
2. **Browser Use (open-source Python library)** performs natural-language browser tasks in a browser process controlled by your server.
3. **Playwright** performs deterministic browser interactions and validation. It is a browser automation tool, not a standalone reasoning model.
4. **OpenHands Server** handles isolated coding tasks. Its server API supports conversation creation and event submission; use the current V1 API routes documented by OpenHands: https://github.com/All-Hands-AI/OpenHands-Server

These tools are not automatically installed by the Android APK. The server administrator must install, configure, and expose them as tools to the LangGraph assistant. Keep each tool in a restricted workspace or browser profile.

## Model endpoint

For a fully self-hosted stack, point the server-side agent model at an OpenAI-compatible inference endpoint backed by a model whose license permits your use. vLLM is one option. The Android app does not need a model-provider key when all inference is performed by your server.

A server, GPU/CPU capacity, model files, storage, and bandwidth are still required. Open-source software does not mean unlimited free hosting.

## Safety and deployment requirements

- Expose the service only through HTTPS and require authentication. Never publish an unauthenticated task-execution endpoint.
- Keep model, browser, and OpenHands credentials on the server. Never put them in the APK.
- Run browser and coding tools in isolated containers with per-user workspaces and resource limits.
- Require explicit confirmation before external submissions, purchases, deleting files, changing account settings, publishing, or other consequential actions.
- Do not let the agent read passwords, payment secrets, private authentication codes, or unrelated personal files.
- Apply domain allowlists, request limits, audit logs, timeouts, and a kill switch.

## Current integration boundary

The Android client and encrypted token storage are implemented. Browser Use, Playwright, and OpenHands are server-side integrations, not bundled Android libraries. They become executable from NOVA only after a LangGraph assistant is deployed with those tools attached and its HTTPS URL, assistant ID, and token are configured in the app.
