from pathlib import Path
from app.video.schema import Scene, VideoPlan
from app.video.renderer import render_frame, render_video

def sample_plan():
    return VideoPlan(
        title="باران و خورشید", language="fa", width=640, height=360, fps=12,
        narration_full="ابرها می‌آیند و باران می‌بارد.",
        scenes=[
            Scene("s01","خورشید در آسمان می‌درخشد.","خورشید در آسمان می‌درخشد.","A bright sun with detailed rays above distant hills",2,"pan-left","dawn",["sun","cloud"]),
            Scene("s02","باران روی دریا می‌بارد.","باران روی دریا می‌بارد.","Rain falling over layered ocean waves",2,"track","cool",["rain","ocean","cloud"]),
            Scene("s03","ماه بر آب می‌تابد.","ماه بر آب می‌تابد.","Moonlight reflection over a calm sea",2,"push-in","midnight",["moon","ocean"]),
        ])

def test_frame_size():
    plan=sample_plan(); image=render_frame(plan.scenes[0],plan,0.3,0)
    assert image.size==(640,360)

def test_render_mp4(tmp_path):
    output=tmp_path/"sample.mp4"
    render_video(sample_plan(),str(output))
    assert output.exists() and output.stat().st_size>1000


def test_generate_job_tracks_progress_and_returns_download_url(monkeypatch, tmp_path):
    from app import main
    plan = sample_plan()
    monkeypatch.setattr(main, "OUTPUT_DIR", tmp_path)
    monkeypatch.setattr(main, "create_plan", lambda prompt, passes: plan)

    def fake_render(_plan, destination, progress_callback=None):
        Path(destination).write_bytes(b"fake-mp4-content")
        if progress_callback:
            progress_callback(1.0)

    monkeypatch.setattr(main, "render_video", fake_render)
    monkeypatch.setattr(main, "synthesize_narration", lambda *args: None)

    from fastapi import BackgroundTasks
    tasks = BackgroundTasks()
    response = main.generate(
        main.GenerateRequest(prompt="یک ویدیوی آزمایشی بساز", qa_passes=0),
        tasks,
    )
    job_id = response["job_id"]
    assert response["status"] == "queued"
    assert response["status_url"] == f"/v1/jobs/{job_id}"
    assert main.get_job(job_id)["status"] == "queued"

    task = tasks.tasks[0]
    task.func(*task.args, **task.kwargs)
    job = main.get_job(job_id)
    assert job["status"] == "completed"
    assert job["progress"] == 100
    assert job["video_url"] == f"/v1/videos/{job_id}"
    assert job["scene_count"] == 3
    assert (tmp_path / f"{job_id}.mp4").read_bytes() == b"fake-mp4-content"
    saved_state = tmp_path / ".jobs" / f"{job_id}.json"
    assert saved_state.is_file()
    assert main._load_jobs(tmp_path)[job_id]["status"] == "completed"


def test_engine_restart_marks_interrupted_jobs_failed(tmp_path):
    import json
    from app.main import _load_jobs

    state_dir = tmp_path / ".jobs"
    state_dir.mkdir()
    job_id = "012345abcdef"
    (state_dir / f"{job_id}.json").write_text(json.dumps({
        "job_id": job_id,
        "status": "rendering",
        "progress": 45,
        "message": "در حال رندر",
    }), encoding="utf-8")

    restored = _load_jobs(tmp_path)
    assert restored[job_id]["status"] == "failed"
    assert restored[job_id]["progress"] == 100
    assert "restarted" in restored[job_id]["error"]
    persisted = json.loads((state_dir / f"{job_id}.json").read_text(encoding="utf-8"))
    assert persisted["status"] == "failed"


def test_unknown_job_returns_404():
    import pytest
    from fastapi import HTTPException
    from app.main import get_job

    with pytest.raises(HTTPException) as error:
        get_job("unknown12345")
    assert error.value.status_code == 404

def test_video_download_rejects_invalid_job_id():
    import pytest
    from fastapi import HTTPException
    from app.main import download_video

    with pytest.raises(HTTPException) as error:
        download_video("../secret")
    assert error.value.status_code == 404



def test_generate_rejects_partial_provider_settings():
    import pytest
    from fastapi import BackgroundTasks, HTTPException
    from app import main

    request = main.GenerateRequest(
        prompt="یک ویدیوی آموزشی بساز",
        provider_api_key="temporary-test-key",
    )
    with pytest.raises(HTTPException) as error:
        main.generate(request, BackgroundTasks(), engine_token=None)
    assert error.value.status_code == 422


def test_generate_requires_https_for_app_provider_credentials():
    import pytest
    from fastapi import BackgroundTasks, HTTPException
    from app import main

    request = main.GenerateRequest(
        prompt="یک ویدیوی آموزشی بساز",
        provider_base_url="http://provider.example/v1",
        provider_api_key="temporary-test-key",
        provider_model="test-model",
    )
    with pytest.raises(HTTPException) as error:
        main.generate(request, BackgroundTasks(), engine_token=None)
    assert error.value.status_code == 422



def test_generate_rejects_non_https_fallback_provider():
    import pytest
    from fastapi import BackgroundTasks, HTTPException
    from app import main

    request = main.GenerateRequest(
        prompt="یک ویدیوی آموزشی بساز",
        provider_base_url="https://primary.example/v1",
        provider_api_key="temporary-primary-key",
        provider_model="primary-model",
        fallback_base_url="http://backup.example/v1",
        fallback_api_key="temporary-backup-key",
        fallback_model="backup-model",
    )
    with pytest.raises(HTTPException) as error:
        main.generate(request, BackgroundTasks())
    assert error.value.status_code == 422


def test_engine_token_protects_generation_and_job_endpoints(monkeypatch):
    import pytest
    from fastapi import BackgroundTasks, HTTPException
    from app import main

    monkeypatch.setenv("AVS_ENGINE_API_TOKEN", "a-long-test-token")
    request = main.GenerateRequest(prompt="یک ویدیوی آزمایشی بساز", qa_passes=0)
    with pytest.raises(HTTPException) as missing:
        main.generate(request, BackgroundTasks(), engine_token=None)
    assert missing.value.status_code == 401

    response = main.generate(
        request,
        BackgroundTasks(),
        engine_token="a-long-test-token",
    )
    assert main.get_job(response["job_id"], engine_token="a-long-test-token")["status"] == "queued"
    with pytest.raises(HTTPException) as invalid:
        main.get_job(response["job_id"], engine_token="wrong-token")
    assert invalid.value.status_code == 401


def test_engine_token_disabled_when_not_configured(monkeypatch):
    from app.main import _require_engine_token
    monkeypatch.delenv("AVS_ENGINE_API_TOKEN", raising=False)
    _require_engine_token(None)
