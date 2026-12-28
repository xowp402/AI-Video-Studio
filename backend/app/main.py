from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from pathlib import Path
import uuid
from .prompt_engine import create_plan
from .video.renderer import render_video
from .video.audio import synthesize_narration, mux_audio

app = FastAPI(title="AI Video Studio Engine", version="0.3.0")
OUTPUT_DIR = Path(__file__).resolve().parents[2] / "outputs"
OUTPUT_DIR.mkdir(parents=True, exist_ok=True)

class GenerateRequest(BaseModel):
    prompt: str = Field(min_length=5, max_length=12000)
    qa_passes: int = Field(default=2, ge=0, le=4)

@app.get("/health")
def health():
    return {"status":"ok", "service":"avs-render-engine", "version":"0.3.0"}

@app.post("/v1/generate")
def generate(req: GenerateRequest):
    try:
        plan = create_plan(req.prompt, req.qa_passes)
        job_id = uuid.uuid4().hex[:12]
        output = OUTPUT_DIR / f"{job_id}.mp4"
        render_video(plan, str(output))
        audio_path = OUTPUT_DIR / f"{job_id}.mp3"
        audio = synthesize_narration(plan.narration_full, plan.language, str(audio_path))
        if audio:
            final_output = OUTPUT_DIR / f"{job_id}_with_audio.mp4"
            mux_audio(str(output), audio, str(final_output))
            output.unlink(missing_ok=True)
            audio_path.unlink(missing_ok=True)
            output = final_output
        return {"job_id":job_id,"video":str(output),"audio_included":bool(audio),"plan":plan.to_dict()}
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc)) from exc
