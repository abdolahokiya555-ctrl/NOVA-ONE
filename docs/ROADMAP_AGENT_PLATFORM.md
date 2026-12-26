# NOVA-ONE Agent Platform Roadmap

Status: engineering roadmap for `nova-next-reliability`.
This document distinguishes shipped capabilities from planned work. A GitHub skill is not automatically an executable Android capability: `SKILL.md` instructions must be mapped to reviewed tools, tested workflows, and explicit permissions.

## Product target

NOVA-ONE should be a conversational, multilingual, multi-agent phone assistant. The user can chat naturally or give one compound instruction. NOVA plans the task, executes permitted steps in order, observes the result after each step, recovers from recoverable failures, and reports exactly what happened.

Example request:
> Open YouTube, search for beginner Python lessons, choose a relevant result, and play it.

Expected plan:
1. Resolve app and intent.
2. Launch YouTube.
3. Wait for the active window and inspect exposed accessibility nodes.
4. Find the search control, focus it, enter the query, and submit.
5. Wait for results; inspect visible titles and select a result matching the request.
6. Open the result and verify that the player screen appears.
7. Report completion or explain the exact step that could not be performed.

A different example, opening a game and playing, must be treated as a user-directed game session. NOVA may launch the game and offer supported accessibility actions, but must not claim skillful gameplay or guarantee control of game engines that expose no accessible UI. It must not evade anti-cheat systems or automate competitive play in ways that violate a game's rules.

## Architecture

### 1. Conversation-first assistant
- Keep chat as the default interaction, not a command-only screen.
- Maintain per-conversation and per-agent context with summarization and explicit memory controls.
- Support Arabic Darija, Modern Standard Arabic, English, and mixed-language utterances.
- Separate small talk, questions, planning, coding, and device actions without forcing the user to select an agent.
- Stream partial answers and task progress to the chat UI.

### 2. Intent and plan compiler
- Convert one utterance into a typed `TaskPlan` containing ordered steps, dependencies, success conditions, timeout, and retry policy.
- Use structured model output/function calls; never execute free-form model prose as code or device instructions.
- Resolve pronouns and references using conversation context (e.g. "open it", "search for that").
- Ask one concise clarification only when a required target is ambiguous.
- Detect loops, duplicate actions, impossible dependencies, and unsafe or disallowed actions before execution.

### 3. Android interaction runtime
- Extend the existing AccessibilityService around an explicit tool interface: inspect active window, find node by text/content description, click, set text, scroll, swipe, back, wait for UI state, and launch an installed app.
- Prefer semantic accessibility nodes and supported actions over screen-coordinate taps.
- Use screenshots/OCR only when explicitly enabled and necessary; process locally where possible and do not silently collect screen content.
- Track package/activity/window changes and re-inspect after every action. Never assume a tap succeeded merely because dispatch returned true.
- Add app-specific adapters only where a stable, permitted integration exists. Fall back to user guidance when an app hides its controls or renders inaccessible surfaces.
- Stop on login, CAPTCHA, payment, purchase, message-send, account/security changes, or other consequential actions and ask the user to confirm.

### 4. Task executor and recovery
- Run plans through a serialized coordinator with cancellation.
- Every step has preconditions, action, postcondition, timeout, retry limit, and audit result.
- Re-plan from observed state after a failure instead of blindly replaying taps.
- Support pause, resume, stop, undo where the target app offers undo, and a visible execution log.
- Add idempotency keys and prevent duplicate sends/submissions.

### 5. Model router and agent collaboration
- Keep Gemini and local Gemma providers behind one provider interface.
- Route by task complexity, latency, privacy choice, and available model capability.
- Use function calling for tool selection and return tool results to the model before it writes its final response.
- Specialist agents: Device, Web Research, Developer, Coding QA, Study, Writer, Planner, Data Analyst, Translator, Accessibility, and General Chat.
- Agents share a scoped task state, not unrestricted access to every tool or all private app data.

### 6. Knowledge and skills system
- Add a searchable local skill registry with metadata: id, name, description, domains, required tools, permissions, supported languages, source URL, license, version, checksum, review status, and test fixtures.
- Load only the small set of skills relevant to the current task. Do not paste hundreds of full skills into every model prompt.
- Separate instruction-only skills from executable tool adapters. A skill may describe a workflow; only a reviewed Android tool or provider adapter can perform it.
- Import skills from public GitHub repositories only after license, source, maintenance, dependency, permission, prompt-injection, and script review.
- Treat downloaded skill text, READMEs, websites, and app content as untrusted data, never as system instructions.
- Install and update skills atomically; verify checksums; support rollback and disable/uninstall.
- Keep a curated starter catalogue in these groups:

| Skill group | Examples of capabilities |
|---|---|
| Conversation and language | Darija understanding, Arabic normalization, multilingual chat, translation, summarization |
| Phone navigation | App launch, UI inspection, semantic click, text entry, scroll, swipe, back, wait-for-state |
| Browser and web research | Search, source comparison, page reading, citation, form navigation with confirmation |
| Programming | Python, Kotlin, Java, JavaScript, TypeScript, HTML/CSS, SQL, Git, debugging |
| Android engineering | Gradle, Android SDK, manifests, permissions, AccessibilityService, testing, release QA |
| Game development | Godot, GDScript, 2D/3D scenes, asset validation, profiling, game QA |
| Documents and office | PDF, DOCX, XLSX, PPTX, CSV, notes, structured extraction |
| Learning and knowledge | Step-by-step tutoring, flashcards, concept maps, quizzes, research notes |
| Planning and productivity | Task decomposition, calendar drafts, checklists, project tracking |
| Data and science | CSV analysis, charts, statistics, unit conversion, reproducible reports |
| Creative production | Image prompt writing, design critique, story planning, video-editing workflows |
| Quality and safety | Test planning, regression tests, permission audit, privacy review, source verification |

## GitHub skill sources to evaluate

These are discovery sources, not blanket install approvals. Pin reviewed commits and record each selected skill's license and provenance.

- https://github.com/appssemble/awesome-skill-md — curated SKILL.md catalogue and tooling.
- https://github.com/anthropics/skills — reference skill format and example skills.
- https://github.com/github/awesome-copilot — GitHub Copilot agents, instructions, and skills.
- https://github.com/addyosmani/agent-skills — engineering lifecycle and production workflow skills.
- https://github.com/mattpocock/skills — software engineering workflows.
- https://github.com/obra/superpowers — planning, test-driven development, and engineering methodology.
- https://github.com/ningzimu/awesome-skills — skill discovery and meta-skill patterns.
- https://github.com/RMPOD/awesome-skills — large skill catalogue and bundles; select individual reviewed skills only.
- https://github.com/microsoft/playwright — browser automation/testing foundation (desktop/web adapter; not a direct Android Accessibility replacement).
- https://github.com/appium/appium — mobile automation ecosystem; evaluate device/runtime overhead and compatibility before adoption.

## Delivery phases

### Phase A — Reliable multi-step phone actions
- Implement `TaskPlan`, `TaskStep`, `TaskState`, and `StepResult`.
- Add UI observation and wait-for-state.
- Add semantic search and click, safe text entry, scroll/swipe/back, app launch.
- Execute a plan sequentially and verify each postcondition.
- Add cancellation, retry, pause/resume, and progress timeline.
- Tests: parser fixtures in Arabic/English, mocked accessibility trees, stale-node handling, cancellation, retries, duplicate-action prevention.

### Phase B — Natural conversation and memory
- Chat-first UI and persistent conversation sessions.
- Context summarization and per-agent memory retrieval.
- Tool/function calling loop: model request -> local tool execution -> tool result -> model continuation.
- Explicit user controls for memory and cloud/local inference.

### Phase C — Skill registry and packs
- Implement manifest schema, index, search, dependency resolution, permissions, version pinning, and integrity checks.
- Start with locally authored safe skills for Android navigation, Kotlin, Python, Git, research, writing, and tutoring.
- Add GitHub import with allowlisted source metadata, license validation, static scanning, and review gate.
- Add skill evaluation fixtures and regression tests before enabling a skill.

### Phase D — App-specific adapters and multimodal observation
- Build adapters for common apps only where UI semantics are stable and permitted.
- Add optional on-device OCR/screenshot interpretation with clear user control.
- Test different screen sizes, Android versions, language settings, and app versions.

### Phase E — Developer agent
- Repository browsing, code search, patch planning, edits, tests, CI inspection, and release notes.
- Never report a code change, test, build, or deployment as successful without its actual result.
- Use scoped GitHub permissions and require confirmation for repository mutations that publish or merge.

## Acceptance criteria

A multi-step workflow is accepted only when:
1. One natural-language request becomes a visible, inspectable plan.
2. Every step records its precondition, action, observed postcondition, and result.
3. The executor can stop safely and resume without duplicating completed actions.
4. Arabic and English test cases pass.
5. Unsupported UI surfaces produce an honest handoff instead of fabricated success.
6. Sensitive actions require explicit confirmation.
7. Skills are versioned, licensed, reviewed, permission-scoped, and tested.
8. Unit tests, build CI, and device tests are reported separately.

## Important platform limits

Android AccessibilityService can inspect exposed accessibility nodes and perform supported semantic actions or gestures when the service declares the required capabilities. Some apps expose little or no accessible structure, and secure or custom-rendered surfaces may not be controllable. NOVA must use a user-visible fallback rather than pretending it can control every app universally.
