# AI Video Studio — SRS (working baseline)

- Android-first application; minimum Android 10 (API 29).
- Hybrid architecture: local capabilities plus cloud AI and processing.
- Local/guest use must be possible without account registration.
- Optional online account supports synchronization and cloud backup.
- Chat-first dark UI with left navigation drawer; Persian RTL and English LTR.
- Multi-provider AI connection manager; secrets must not be embedded in the APK.
- Automatic provider selection by task; manual provider/group selection remains optional.
- Team orchestration, shared project memory, Project Bible, and resumable task queue.
- Reference uploads: images, video, and documents, subject to provider limits.
- Independent image/video, audio, research, editing, and quality-control engines.
- MP4 final delivery in chat; local and cloud project storage.
- Central skills/protocol library, plugin system, update manager, security manager,
  diagnostics, notifications, privacy controls, and backup/recovery.
- Automatic and manual modes where the user previously requested both.
- Cost reporting without an app-imposed budget cap; provider quotas and charges still apply.
- Build outputs: installable APK and complete source ZIP.
- Candidate stack: Kotlin, Jetpack Compose, FastAPI, PostgreSQL, Redis/Celery,
  Room, HTTPS, and FFmpeg. Versions and production suitability require validation.

## Non-goals for the first milestone

The first milestone is a buildable Android shell with local chat persistence and
navigation placeholders. It does not yet connect to AI providers or generate videos.


## Current implementation milestone (0.2.0)

- The Android shell includes a chat-first screen and navigation drawer.
- Chat messages are stored locally using a simple preferences-backed JSON store.
- The user can select a document/media item through Android's system document picker;
  its display name and persisted URI are stored with the message.
- Selected files are not uploaded to any AI provider yet.
- Feature destinations remain placeholders.
- No APK build has been verified in this environment.


## Android video-generation milestone (0.3.0)

- A dedicated video-generation screen is available from the navigation drawer.
- The screen can check the configured engine's `/health` endpoint.
- It submits a prompt to `POST /v1/generate`, waits for the synchronous render, downloads the MP4 from `GET /v1/videos/{job_id}`, and saves it to the Android shared Movies/AI Video Studio collection.
- The backend returns a stable job identifier, video URL, audio-included flag, duration, and storyboard metadata.
- Backend tests cover MP4 delivery metadata and reject malformed download identifiers.

## Remaining work / limitations

- The engine currently runs on a separate computer or server; it is not embedded as an offline renderer in the APK.
- The server-side engine needs its own provider environment variables. Android chat-provider settings do not automatically configure the rendering server.
- Generation is synchronous and has no resumable queue or live percentage progress yet.
- Server authentication, encrypted transport deployment, multi-project history, real attachment ingestion, and production release signing remain future work.
