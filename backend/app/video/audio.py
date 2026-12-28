"""Optional multilingual TTS adapter. Requires edge-tts and an internet connection."""
import asyncio, os, subprocess
from pathlib import Path

async def _synthesize(text: str, voice: str, destination: str):
    import edge_tts
    communicate = edge_tts.Communicate(text=text, voice=voice)
    await communicate.save(destination)

def synthesize_narration(text: str, language: str, destination: str) -> str | None:
    if not text.strip(): return None
    try:
        import edge_tts  # noqa: F401
    except ImportError:
        return None
    voices = {
        "fa": os.getenv("AVS_TTS_VOICE", "fa-IR-DilaraNeural"),
        "en": os.getenv("AVS_TTS_VOICE", "en-US-GuyNeural"),
        "ar": os.getenv("AVS_TTS_VOICE", "ar-SA-HamedNeural"),
        "es": os.getenv("AVS_TTS_VOICE", "es-ES-AlvaroNeural"),
        "fr": os.getenv("AVS_TTS_VOICE", "fr-FR-HenriNeural"),
    }
    voice=voices.get(language, os.getenv("AVS_TTS_VOICE", "en-US-GuyNeural"))
    Path(destination).parent.mkdir(parents=True,exist_ok=True)
    asyncio.run(_synthesize(text,voice,destination))
    return destination

def mux_audio(video_path: str, audio_path: str, output_path: str) -> str:
    ffmpeg=os.getenv("AVS_FFMPEG","ffmpeg")
    cmd=[ffmpeg,"-y","-i",video_path,"-i",audio_path,"-map","0:v:0","-map","1:a:0","-c:v","copy","-c:a","aac","-shortest","-movflags","+faststart",output_path]
    run=subprocess.run(cmd,capture_output=True,text=True)
    if run.returncode: raise RuntimeError("Audio mux failed: "+run.stderr[-1200:])
    return output_path
