# Chromium for Android

Chromium is a Java-first Android assistant. Groq supplies language-model reasoning; Android-side capabilities own file access, Library, persistent memory, research retrieval, scheduling, notifications and local utilities.

## Build
Android 7.0+ (API 24), 64-bit arm64-v8a phones and x86_64 emulators. The GitHub Actions workflow fetches the offline voice model, builds separate arm64-v8a and x86_64 debug/release APKs, runs tests/lint, enforces a 150 MiB maximum per APK, and publishes tagged builds as GitHub Releases. Use the arm64-v8a release APK on most Android phones.

## Architecture
- **Groq**: configurable reasoning model only. No Compound models; hosted browser/code tools are not required.
- **Native tools**: safe calculator, isolated JavaScript interpreter and restricted Python AST interpreter (no user-code imports, attributes, Java/Android, network or filesystem access), HTTPS fetch, app-side web search, Wikimedia Commons image search with license attribution, workspace and Library operations.
- **Library**: separate reusable private file store with metadata/hash index, attachment chips/removal, import progress, in-app image/audio/video/PDF previews, and persistent OCR/media-analysis caches that are reused across chats.
- **Rendering**: Markdown headings and tables, native Mermaid TD/TB flowcharts, bar charts, copyable code blocks, local Python/JavaScript execution controls, and one-tap response copying.
- **Memory**: separate persistent fact store.
- **Tasks**: persistent queue, Android AlarmManager scheduling, foreground notifications, saved agent/tool checkpoints, automatic continuation across reasoning batches, and retry after rate limits or errors. There is no app-imposed daily task counter; Android may defer alarms and enforce foreground-service limits.
- **Plugins/adapters**: installable declarative HTTPS adapter manifests. The base app does not contain vendor-specific integrations or execute downloaded code. Credentials are supplied by the user at invocation from their Vault.
- **Voice**: Android system speech recognition for dictation, plus a bundled offline British male TTS voice (Southern English Male, Apache-2.0) fetched and packaged by GitHub Actions. Android-installed English voices remain an optional fallback/alternative.
- **Audio attachments**: Android 13+ on-device speech recognition can transcribe compatible imported audio files using Android's audio-source input; availability depends on the device's installed recognizer. Video audio is extracted locally where its codec/container is supported. Older Android versions retain microphone dictation but cannot use this file-input path.
- **Camera and document scanner**: captures full-resolution photos into the private Library and provides Google's on-device ML Kit multi-page scanner with crop, perspective correction, filters and PDF/JPEG output. The scanner UI and models are dynamically supplied by Google Play services; first use may require a download.
- **Code execution scope**: the app includes sandboxed JavaScript plus a restricted Python subset interpreter. The Python interpreter allows arithmetic, collections, variables, conditionals, bounded loops, user-defined functions, tuple unpacking, comprehensions, whitelisted collection methods, and selected numeric/statistical functions; imports, arbitrary attribute access, file/network/process APIs, and Java/Android access are blocked. This is deliberately not unrestricted CPython.
- **Image research**: Wikimedia Commons results include source/license/creator metadata; saved images receive a separate attribution record in the Library.

The app requests access to files through Android's Storage Access Framework. API keys are configured in app Settings and are never stored in GitHub Actions.
