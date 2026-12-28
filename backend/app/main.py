from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field
from pathlib import Path
import uuid

from .prompt_engine import create_plan
from .video.renderer import render_video
from .video.audio import synthesize_narration, mux_audio

app = FastAPI(title="AI Video Studio Engine", version="0.4.0")
OUTPUT_DIR = Path(__file__).resolve().parents[2] / "outputs"
OUTPUT_DIR.mkdir(parents=True, exist_ok=True)


class GenerateRequest(BaseModel):
    prompt: str = Field(min_length=5, max_length=12000)
    qa_passes: int = Field(default=2, ge=0, le=4)


@app.get("/health")
def health():
    return {"status": "ok", "service": "avs-render-engine", "version": "0.4.0"}


@app.post("/v1/generate")
def generate(req: GenerateRequest):
    job_id = uuid.uuid4().hex[:12]
    silent_output = OUTPUT_DIR / f"{job_id}_silent.mp4"
    audio_path = OUTPUT_DIR / f"{job_id}.mp3"
    final_output = OUTPUT_DIR / f"{job_id}.mp4"
    try:
        plan = create_plan(req.prompt, req.qa_passes)
        render_video(plan, str(silent_output))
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
        return {
            "job_id": job_id,
            "status": "completed",
            "video_url": f"/v1/videos/{job_id}",
            "audio_included": audio_included,
            "audio_error": audio_error,
            "duration_seconds": sum(scene.duration for scene in plan.scenes),
            "plan": plan.to_dict(),
        }
    except Exception as exc:
        silent_output.unlink(missing_ok=True)
        audio_path.unlink(missing_ok=True)
        final_output.unlink(missing_ok=True)
        raise HTTPException(status_code=500, detail=str(exc)) from exc


@app.get("/v1/videos/{job_id}")
def download_video(job_id: str):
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
