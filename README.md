# Chromium for Android

Chromium is an Android-first AI work environment. Groq supplies the language model; the application owns tools, orchestration, Library, persistent memory, storage, research queues and integrations.

## Build

Requires JDK 17, Android SDK 35 and Gradle 8.9 or compatible. Run `gradle assembleDebug assembleRelease`.

## Architecture

- `Agent`: Groq reasoning and tool-call loop.
- `Tools`: application-side tool execution; Groq-hosted Browser Search and Code Interpreter are not required.
- `LibraryStore`: durable reusable files and metadata indexes, separate from chats.
- `MemoryStore`: durable memory, separate from chat transcripts and Library blobs.
- `TaskQueue`: persistent task records and schedule metadata.
- `TaskService`: Android foreground-service entry point for visible long-running work.

## Constraints

- No external application server.
- Credentials remain local in app preferences/Vault integration; never commit secrets.
- Optional service adapters are not bundled into the base APK.
- Release APK must remain at or below 150 MiB; CI fails otherwise.

## Current implementation status

This repository is the initial native foundation. Rich document rendering, safe sandboxed code execution, full adapter installation/runtime, task scheduler recovery/Worker integration, local TTS asset selection, and comprehensive automated tests are staged for subsequent implementation and validation. The CI workflow is the build gate, not a claim that all capabilities are complete.
