# AI Video Studio — Python rendering engine (0.5.0)

## Provider settings

The engine uses an OpenAI-compatible `/chat/completions` endpoint. For quick local setup, edit `backend/app/config.py` and fill `API_BASE_URL`, `API_KEY`, and `MODEL_NAME`. Environment variables override these values. Alternatively set:

```bash
AVS_API_BASE_URL=https://your-provider.example/v1
AVS_API_KEY=your-secret-key
AVS_MODEL=your-model-name
AVS_FALLBACK_API_BASE_URL=https://backup-provider.example/v1
AVS_FALLBACK_API_KEY=your-backup-secret
AVS_FALLBACK_MODEL=your-backup-model
```

Do not commit real API keys. The environment variables are preferred over hard-coding credentials in a distributable APK.

## Run locally

Install FFmpeg and Python 3.10+, then:

```bash
python -m venv .venv
source .venv/bin/activate   # Windows: .venv\\Scripts\\activate
pip install -r requirements.txt
pip install -e .
python -m app.cli
```

For the HTTP API:

```bash
uvicorn app.main:app --host 127.0.0.1 --port 8765
```

`GET /health` checks the service. `POST /v1/generate` accepts `{"prompt":"...","qa_passes":1}` and immediately returns a `job_id` with HTTP 202. Poll `GET /v1/jobs/{job_id}` for `status`, `progress`, and `message`. When status is `completed`, download the MP4 using the returned `video_url` at `GET /v1/videos/{job_id}`. A failed job returns its error in the job status.

Multilingual TTS is installed from `requirements.txt`; the default Persian voice is Farid. TTS requires an internet connection. If narration fails, the renderer still returns the silent MP4 and includes the narration error in the job status.

## Rendering model

- The LLM creates a structured storyboard, not arbitrary Python source code.
- The complete storyboard is rechecked in multiple QA passes.
- Each visual object is rendered onto an independent full-canvas RGBA layer.
- Clipping is isolated to the object that owns the mask; no shared global clip region is allowed.
- Scene identity and camera movement are checked to catch exact duplicate shots.
- FFmpeg encodes frames to H.264 MP4.

The original Python files are not rewritten or appended at runtime. The CLI imports stable modules and starts a temporary render job. This is safer, debuggable, and prevents a failed render from corrupting the main program.

## Android status

The Android shell remains Kotlin/Jetpack Compose. This Python engine is a backend module, not yet embedded in the APK. A complete on-device APK requires an Android SDK/Gradle build environment and a deliberate Python runtime integration (or a local service packaged with the app). The current build container has no Android SDK or Gradle, so it cannot honestly produce or verify an installable APK here.


## App provider settings for video generation (0.6.0)

The Android app can pass its saved primary and backup provider URLs, models, and API keys to the engine for a single generation job. The engine keeps those values in memory for that job only and does not write them to its configuration file or job status response. The primary provider is used for planning and every QA pass; the backup provider is tried automatically if the primary fails. The app sends this secret only when the engine URL uses HTTPS, or a local loopback address used for development. For a plain HTTP LAN address, the app deliberately does not transmit the key; configure the engine with environment variables instead.

The provider settings are used for both initial storyboard planning and every storyboard QA pass. If no provider settings are included in the request, the engine uses its server-side environment/configuration as before.

## Android video-generation connection (0.6.0)

The Android app's **تولید ویدیو** screen connects to this HTTP service:
1. Start the engine with `uvicorn app.main:app --host 0.0.0.0 --port 8765`.
2. Configure `AVS_API_BASE_URL`, `AVS_API_KEY`, and `AVS_MODEL` on the computer running the engine. Do not put a real key in source control.
3. On the phone, enter the computer's reachable LAN address, for example `http://192.168.1.20:8765`. The emulator default `http://10.0.2.2:8765` is only for an Android emulator on the same host computer.
4. Test the connection, enter a prompt, and start generation. The app downloads the returned MP4 and saves it to **Movies/AI Video Studio**.

Keep this engine on a trusted private network or behind HTTPS. To require a shared access token for generation, job-status polling, and MP4 downloads, set `AVS_ENGINE_API_TOKEN` on the server to a long random secret. The Android **تولید ویدیو** screen has a matching masked token field; the app stores it encrypted with Android Keystore and sends it in the `X-AVS-Engine-Token` header. `GET /health` remains public for connection checks. If the variable is unset, token authentication is disabled for local development. Do not expose an unauthenticated HTTP engine to the public internet. Remote job queues and on-device offline rendering are still not implemented. The text-chat provider settings in Android and the engine's server-side provider settings are separate configurations.
