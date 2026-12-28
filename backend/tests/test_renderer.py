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
