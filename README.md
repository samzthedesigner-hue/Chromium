# Chromium for Android

Chromium is a Java-first Android assistant. Groq supplies language-model reasoning; Android-side capabilities own file access, Library, persistent memory, research retrieval, scheduling, notifications and local utilities.

## Build
Android 7.0+ (API 24), 64-bit arm64-v8a phones and x86_64 emulators. The GitHub Actions workflow fetches the pinned sherpa-onnx Android runtime and offline voice model, builds a universal arm64-v8a + x86_64 debug/release APK, runs tests/lint and Android 15/16 emulator checks, enforces a 150 MiB maximum APK size, and publishes tagged builds as GitHub Releases. The full pipeline runs on main-branch commits, manual dispatch and release tags. Emulator jobs use the stable Ubuntu 24.04 hosted image and explicit software-rendering options.

## Architecture
- **Groq**: configurable reasoning model, default `openai/gpt-oss-20b`. Interactive chat responses stream progressively, including reconstruction of streamed function/tool calls. Groq supplies reasoning while Chromium native tools handle search, code execution and device operations. No Compound models.
- **Native tools**: safe calculator, isolated JavaScript interpreter and restricted Python AST interpreter with curated safe imports (math, statistics, random and json), while blocking arbitrary imports, unsafe attributes, Java/Android, network and filesystem access, HTTPS fetch, app-side web search, Wikimedia Commons image search with license attribution, workspace and Library operations.
- **Library**: separate reusable private file store with metadata/hash index, attachment chips/removal, import progress, in-app image/audio/video/PDF previews, and persistent OCR/media-analysis caches that are reused across chats.
- **Rendering**: Markdown headings and tables, native Mermaid TD/TB flowcharts, bar charts, selectable assistant text, copy controls on fenced code blocks only, and local Python/JavaScript execution controls.
- **Memory**: separate persistent fact store.
- **Tasks**: persistent priority queue (urgent/high/normal/low), task dependencies, project scopes, WorkManager scheduling across process death and device reboot, foreground notifications, checkpointed execution, automatic continuation across reasoning batches, and retry after rate limits or errors. Eligible due tasks are dispatched by priority; dependents are released only after prerequisites complete and are blocked if a prerequisite is cancelled. Android 15+ data-sync foreground-service time limits are handled by saving state and resuming from the last checkpoint. There is no app-imposed daily task counter; Android may defer scheduled work and enforce foreground-service limits. Tasks can be paused, resumed, cancelled or removed from the task manager.
- **Plugins/adapters**: search the official MCP Registry for remote Streamable HTTP servers and install generic declarative HTTPS REST adapter manifests. MCP tools are discovered from their live schemas, cached locally and exposed as Groq function tools. Users manage Vault header bindings and per-tool permissions; REST actions and MCP tools default to confirmation, and background research can call only actions explicitly granted read permission (or explicitly allowed operations). Chromium does not bundle vendor-specific integrations or download/execute local plugin code.
- **Voice**: Android system speech recognition for dictation, plus a bundled offline American male TTS voice (Joe, CC0 1.0) with sherpa-onnx and a local en-US lexicon, fetched and packaged by GitHub Actions. Android-installed English voices remain an optional fallback/alternative.
- **Audio attachments**: Android 13+ on-device speech recognition can transcribe compatible imported audio files using Android's audio-source input; availability depends on the device's installed recognizer. Video audio is extracted locally where its codec/container is supported. Older Android versions retain microphone dictation but cannot use this file-input path.
- **Camera and document scanner**: captures full-resolution photos into the private Library and provides Google's on-device ML Kit multi-page scanner with crop, perspective correction, filters and PDF/JPEG output. The scanner UI and models are dynamically supplied by Google Play services; first use may require a download.
- **Code execution scope**: the app includes sandboxed JavaScript plus a restricted Python subset interpreter. The Python interpreter allows arithmetic, collections, variables, conditionals, bounded loops, user-defined functions, tuple unpacking, comprehensions, whitelisted collection methods, and selected numeric/statistical functions; only curated imports from math, statistics, random and json are allowed; arbitrary imports, unsafe attribute access, file/network/process APIs, and Java/Android access are blocked. This is deliberately not unrestricted CPython.
- **Image research**: Wikimedia Commons results include source/license/creator metadata; saved images receive a separate attribution record in the Library.

The app requests access to files through Android's Storage Access Framework. API keys are configured in app Settings and are never stored in GitHub Actions. For local builds, run `bash scripts/fetch-sherpa-onnx.sh` before Gradle; CI runs this checksum-verified dependency fetch automatically.


## Media and document processing

- Android's on-device SpeechRecognizer handles imported audio transcription and microphone dictation; no Whisper model or cloud transcription provider is used.
- Video analysis samples visual frames and passes its embedded audio track directly to Android's MediaExtractor/MediaCodec decoder and on-device recognizer.
- The offline American male speech voice is generated locally with sherpa-onnx and the Joe VITS-Piper model. Long responses are split into sentence-sized batches and assembled into a single WAV playback file. Android Text-to-Speech remains the fallback.
- The build downloads and pins the voice model and en-US lexicon by SHA-256, then packages the model, tokens, lexicon and CC0/Apache/CMU BSD licence notices. No Piper/eSpeak native phonemizer is bundled or required.
- Library indexing supports text/Markdown/CSV/JSON/XML/HTML, DOCX, XLSX, PPTX, ODT, ODS and EPUB. Selectable text in digital PDFs is extracted and indexed locally; scanned and image-based PDF pages use on-device OCR when requested.

## Build and release

GitHub Actions uses a standard ubuntu-latest hosted runner, JDK 17, Android SDK 35 and Gradle 8.9. The universal APK is assembled first, followed by Python sandbox tests, Android unit tests, Android lint and Android 15 and Android 16 emulator launch smoke tests. The workflow enforces the 150 MiB per-APK ceiling, uploads build artifacts, and publishes release APKs for v* tags. Release signing currently uses the CI debug signing key and is suitable for test distribution only; a persistent private release keystore must be configured before production updates.

## Plugin credential safety

Adapter manifests cannot choose a Vault credential. The catalogue combines official MCP Registry results for remote Streamable HTTP servers with web-discovered REST adapter manifests; users can also paste an HTTPS JSON manifest URL. Installed plugins expose update, enable/disable, remove, safe connection tests, Vault header bindings and per-action permissions. REST actions and MCP tools default to confirmation; background research can use only read-only actions the user has explicitly permitted. Global autonomy controls also support tool, project and task scopes. See docs/PLUGIN_ADAPTER.md.

- CSV Library files can be read, summarized, and edited (cell updates, row additions/deletions, and column renaming) with explicit save confirmation. DOCX text replacement spans Word formatting runs and also updates headers, footers, footnotes, endnotes and comments while retaining other package parts, including embedded images.
- Library imports are SHA-256 indexed; duplicate groups can be inspected and duplicate copies removed with explicit confirmation.

- Persistent memory facts are deduplicated on save and retrieved by local lexical relevance plus recency; the memory manager can consolidate exact duplicates. No cloud embedding/vector service is required.

- PDF operations use PDFBox-Android locally: inspect page metadata, rotate pages, merge PDFs, and overlay text without rasterizing the existing page content. Each edit saves a new Library copy; the source PDF remains intact. The PDFBox-Android dependency is Apache-2.0.
- XLSX workbooks support confirmed edits to existing cells (text, numeric or blank) by changing only the worksheet XML and preserving the rest of the OOXML package, including embedded images and drawings. The original workbook is retained and the edited copy is added to the Library.
- XLSX worksheets can be read as structured rows (up to 200 rows × 40 columns per call) and existing cells can be edited as text, numbers or blanks while preserving embedded workbook media.
- Scheduled task retries use exponential backoff up to six hours between attempts and remain queued until completed or cancelled; Chromium imposes no daily task counter. Android Doze and foreground-service limits still apply.

If the build job fails with runner_id 0 before any step starts, use the manual **Hosted Runner Probe** workflow. If that one-step probe also fails before allocation, the problem is GitHub hosted-runner eligibility/configuration rather than Chromium source or Gradle; check repository Actions settings, account restrictions, included Actions minutes and spending limits, then contact GitHub Support with the affected run IDs.
- The persistent Library supports nested virtual folders, file moves, folder-specific browsing, rename/delete, indexed search and checksum-based duplicate cleanup. Folder metadata is stored separately from the file bytes.
- OCR and media-analysis results are cached as separate Library indexes so subsequent chats can reuse extracted text and labels without repeating the on-device processing.
- Emulator instrumentation checks cover app launch, encrypted Vault round-trips, Library folder storage, offline TTS assets, WorkManager scheduling/pause/resume/cancel, persistent-memory tool dispatch, MCP schema/header routing and REST/MCP permission enforcement, cross-run DOCX editing with package preservation, and PDF text extraction, overlays, merge and rotation on Android 15 and Android 16. The workflow also runs the restricted Python sandbox test suite before Android unit tests, lint and emulator checks.
- Background research can write uniquely named progress files to the workspace and import completed outputs into the reusable Library without overwriting an existing Library item. Append operations remain foreground-only so interrupted background calls cannot duplicate content.
