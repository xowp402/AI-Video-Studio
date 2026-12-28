"""Interactive console entry point; reusable modules are imported, never injected into this file."""
from pathlib import Path
from .prompt_engine import create_plan
from .video.renderer import render_video
from .video.audio import synthesize_narration, mux_audio

def main():
    print("AI Video Studio — local render engine")
    print("برای ساخت ویدیو، پرامپت را وارد کنید. برای خروج exit بنویسید.\n")
    while True:
        try: prompt=input("پرامپت: ").strip()
        except (EOFError, KeyboardInterrupt): print(); break
        if prompt.lower() in {"exit","quit","خروج"}: break
        if not prompt: continue
        try:
            print("۱/۳ — طراحی صحنه و اصلاح متن...")
            plan=create_plan(prompt,passes=2)
            print(f"۲/۳ — ساخت {len(plan.scenes)} صحنه و رندر فریم‌ها...")
            output=Path(__file__).resolve().parents[2]/"outputs"/"video_latest.mp4"
            render_video(plan,str(output))
            audio_path=output.with_suffix(".mp3")
            audio=synthesize_narration(plan.narration_full,plan.language,str(audio_path))
            if audio:
                mux_audio(str(output),audio,str(output.with_name(output.stem+"_with_audio.mp4")))
                output=output.with_name(output.stem+"_with_audio.mp4")
                audio_path.unlink(missing_ok=True)
            print(f"۳/۳ — انجام شد: {output}\n")
        except Exception as exc:
            print(f"خطا: {exc}\n")

if __name__ == "__main__": main()
