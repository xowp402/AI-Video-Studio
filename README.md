# AI Video Studio

Android-first AI video studio project. Current source package contains:
- Kotlin + Jetpack Compose Android chat shell (v0.2.0 foundation).
- Python 0.3.0 storyboard planner and frame renderer.
- OpenAI-compatible provider configuration via URL, API key, and model.
- Whole-storyboard QA passes, distinct-scene validation, layered Pillow rendering, and FFmpeg MP4 encoding.
- Optional multilingual TTS adapter.

## Important build status

This is an expanded source milestone, **not a completed or verified APK**. The current environment has Java 21 and FFmpeg but no Android SDK and no Gradle installation. Android packaging and in-app Python runtime integration remain outstanding. Do not treat the Python backend as already embedded in the APK.

See `backend/README.md` for running the Python engine and configuring the AI provider.
