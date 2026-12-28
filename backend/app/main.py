from pathlib import Path
from threading import Lock
import json
import os
import hmac
import uuid

from fastapi import BackgroundTasks, FastAPI, HTTPException, Header
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field
from urllib.parse import urlsplit

from .config import ProviderConfig

from .prompt_engine import create_plan
from .video.renderer import render_video
from .video.audio import synthesize_narration, mux_audio

app = FastAPI(title="AI Video Studio Engine", version="0.6.0")
OUTPUT_DIR = Path(__file__).resolve().parents[2] / "outputs"
OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
JOBS_LOCK = Lock()


def _persist_job(job: dict, output_dir: Path | None = None):
    directory = (output_dir or OUTPUT_DIR) / ".jobs"
    directory.mkdir(parents=True, exist_ok=True)
    job_id = str(job.get("job_id", ""))
    if len(job_id) != 12 or not all(char in "0123456789abcdef" for char in job_id):
        raise ValueError("Invalid job id for persistence")
    destination = directory / f"{job_id}.json"
    temporary = directory / f"{job_id}.json.tmp"
    temporary.write_text(json.dumps(job, ensure_ascii=False), encoding="utf-8")
    temporary.replace(destination)


def _load_jobs(output_dir: Path) -> dict[str, dict]:
    directory = output_dir / ".jobs"
    directory.mkdir(parents=True, exist_ok=True)
    loaded: dict[str, dict] = {}
    active_states = {"queued", "planning", "rendering", "narration"}
    for state_file in directory.glob("*.json"):
        try:
            job = json.loads(state_file.read_text(encoding="utf-8"))
            job_id = str(job.get("job_id", ""))
            if len(job_id) != 12 or not all(char in "0123456789abcdef" for char in job_id):
                continue
            if job.get("status") in active_states:
                job.update(
                    status="failed",
                    progress=100,
                    message="موتور پس از شروع این کار دوباره راه‌اندازی شد؛ لطفاً کار تازه‌ای بسازید.",
                    error="The engine restarted before this job completed.",
                )
                _persist_job(job, output_dir)
            loaded[job_id] = job
        except (OSError, ValueError, TypeError, json.JSONDecodeError):
            continue
    return loaded


JOBS: dict[str, dict] = _load_jobs(OUTPUT_DIR)


class GenerateRequest(BaseModel):
    prompt: str = Field(min_length=5, max_length=12000)
    qa_passes: int = Field(default=1, ge=0, le=4)
    provider_base_url: str | None = Field(default=None, max_length=2048)
    provider_api_key: str | None = Field(default=None, max_length=2048)
    provider_model: str | None = Field(default=None, max_length=256)
    fallback_base_url: str | None = Field(default=None, max_length=2048)
    fallback_api_key: str | None = Field(default=None, max_length=2048)
    fallback_model: str | None = Field(default=None, max_length=256)


def _require_engine_token(token: str | None):
    expected = os.getenv("AVS_ENGINE_API_TOKEN", "").strip()
    if expected and (not token or not hmac.compare_digest(token, expected)):
        raise HTTPException(status_code=401, detail="Invalid or missing engine token")


def _update_job(job_id: str, **values):
    with JOBS_LOCK:
        if job_id in JOBS:
            JOBS[job_id].update(values)
            _persist_job(JOBS[job_id])


def _process_job(job_id: str, prompt: str, qa_passes: int, provider_config: ProviderConfig | None = None):
    silent_output = OUTPUT_DIR / f"{job_id}_silent.mp4"
    audio_path = OUTPUT_DIR / f"{job_id}.mp3"
    final_output = OUTPUT_DIR / f"{job_id}.mp4"
    try:
        _update_job(job_id, status="planning", progress=5, message="در حال طراحی سناریو")
        plan = create_plan(prompt, qa_passes, provider_config) if provider_config else create_plan(prompt, qa_passes)
        _update_job(job_id, status="rendering", progress=20, message="سناریو آماده شد؛ رندر صحنه‌ها آغاز شد")
        render_video(
            plan,
            str(silent_output),
            progress_callback=lambda fraction: _update_job(
                job_id,
                status="rendering",
                progress=20 + int(max(0.0, min(1.0, fraction)) * 65),
                message="در حال رندر صحنه‌های ویدیو",
            ),
        )
        _update_job(job_id, status="narration", progress=88, message="در حال ساخت گویندگی")
        audio_error = None
        try:
            audio = synthesize_narration(plan.narration_full, plan.language, str(audio_path))
        except Exception as exc:
            audio = None
            audio_error = str(exc)[:500]

        if audio:
            try:
                mux_audio(str(silent_output), audio, str(final_output))
                audio_included = True
            except Exception as exc:
                audio_error = str(exc)[:500]
                silent_output.replace(final_output)
                audio_included = False
            finally:
                audio_path.unlink(missing_ok=True)
            silent_output.unlink(missing_ok=True)
        else:
            silent_output.replace(final_output)
            audio_included = False

        _update_job(
            job_id,
            status="completed",
            progress=100,
            message="ویدیو آماده دریافت است",
            video_url=f"/v1/videos/{job_id}",
            audio_included=audio_included,
            audio_error=audio_error,
            duration_seconds=sum(scene.duration for scene in plan.scenes),
            title=plan.title,
            scene_count=len(plan.scenes),
        )
    except Exception as exc:
        silent_output.unlink(missing_ok=True)
        audio_path.unlink(missing_ok=True)
        final_output.unlink(missing_ok=True)
        _update_job(job_id, status="failed", progress=100, message="ساخت ویدیو ناموفق بود", error=str(exc)[:1200])


@app.get("/health")
def health():
    return {"status": "ok", "service": "avs-render-engine", "version": "0.6.0"}


@app.post("/v1/generate", status_code=202)
def generate(
    req: GenerateRequest,
    background_tasks: BackgroundTasks,
    engine_token: str | None = Header(default=None, alias="X-AVS-Engine-Token"),
):
    _require_engine_token(engine_token)
    provider_values = (req.provider_base_url, req.provider_api_key, req.provider_model)
    fallback_values = (req.fallback_base_url, req.fallback_api_key, req.fallback_model)
    provider_config = None
    if any(value is not None for value in provider_values + fallback_values):
        if not all(value and value.strip() for value in provider_values):
            raise HTTPException(status_code=422, detail="Provider URL, API key, and model must all be supplied together.")
        parsed = urlsplit(req.provider_base_url)
        if parsed.scheme != "https" or not parsed.netloc:
            raise HTTPException(status_code=422, detail="Provider URL must use HTTPS when API credentials are supplied by the app.")
        if any(value is not None for value in fallback_values):
            if not all(value and value.strip() for value in fallback_values):
                raise HTTPException(status_code=422, detail="Fallback URL, API key, and model must all be supplied together.")
            fallback_parsed = urlsplit(req.fallback_base_url)
            if fallback_parsed.scheme != "https" or not fallback_parsed.netloc:
                raise HTTPException(status_code=422, detail="Fallback provider URL must use HTTPS.")
        provider_config = ProviderConfig(
            base_url=req.provider_base_url.rstrip("/"),
            api_key=req.provider_api_key,
            model=req.provider_model,
            fallback_base_url=(req.fallback_base_url or "").rstrip("/"),
            fallback_api_key=req.fallback_api_key or "",
            fallback_model=req.fallback_model or "",
        )
    job_id = uuid.uuid4().hex[:12]
    with JOBS_LOCK:
        JOBS[job_id] = {
            "job_id": job_id,
            "status": "queued",
            "progress": 0,
            "message": "در صف ساخت ویدیو",
        }
        _persist_job(JOBS[job_id])
    background_tasks.add_task(_process_job, job_id, req.prompt, req.qa_passes, provider_config)
    return {"job_id": job_id, "status": "queued", "status_url": f"/v1/jobs/{job_id}"}


@app.get("/v1/jobs/{job_id}")
def get_job(
    job_id: str,
    engine_token: str | None = Header(default=None, alias="X-AVS-Engine-Token"),
):
    _require_engine_token(engine_token)
    with JOBS_LOCK:
        job = JOBS.get(job_id)
        if job is None:
            raise HTTPException(status_code=404, detail="Job not found")
        return dict(job)


@app.get("/v1/videos/{job_id}")
def download_video(
    job_id: str,
    engine_token: str | None = Header(default=None, alias="X-AVS-Engine-Token"),
):
    _require_engine_token(engine_token)
    if len(job_id) != 12 or not all(c in "0123456789abcdef" for c in job_id):
        raise HTTPException(status_code=404, detail="Video not found")
    video_path = OUTPUT_DIR / f"{job_id}.mp4"
    if not video_path.is_file():
        raise HTTPException(status_code=404, detail="Video not found")
    return FileResponse(
        path=video_path,
        media_type="video/mp4",
        filename=f"ai-video-studio-{job_id}.mp4",
    )
