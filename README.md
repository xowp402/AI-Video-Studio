# AI Video Studio

AI Video Studio is an Android-first project for AI-assisted video planning, generation, and export.

## Current implemented foundation

- Kotlin + Jetpack Compose Android interface with persistent chats and project groups.
- Long-press chat actions for rename and delete.
- OpenAI-compatible chat provider configuration, encrypted API-key storage, model discovery, and optional backup provider.
- Chat attachments: images, text-based files, and text-extractable PDFs are converted into supported chat content. PDF processing is limited to 12 MB and 80 pages; scanned/image-only or encrypted PDFs are not OCR-processed. Unsupported formats are explicitly rejected.
- Video attachments: MP4/MOV/M4V/3GP/WebM files up to 40 MB are inspected by sampling up to five keyframes and sending those frames to a vision-capable chat model. This is visual sampling, not full-motion or audio analysis; providers must support image input.
- Python/FastAPI video engine with storyboard planning, QA passes, layered rendering, FFmpeg MP4 output, optional narration, job progress, and download endpoints.
- Android video screen with job polling, MP4 saving to Movies/AI Video Studio, and recent-video history.
- Optional engine access token, stored encrypted on Android and checked by the backend when configured.

## Important limitations

This is an active development project, not a finished production application. The Python video engine runs separately on a computer or server; it is not embedded in the APK. Fully offline on-device video generation, durable job recovery after server restart, production deployment hardening, and end-to-end testing on a physical Android device remain outstanding. Some navigation sections are placeholders.

A successful CI build confirms source tests and APK compilation only; it does not by itself establish that every feature is complete or production-ready.

## Build and backend

See `backend/README.md` for engine setup, provider configuration, and secure connection instructions. The GitHub Actions workflow builds a debug APK and packages the source tree for development verification.
