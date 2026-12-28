"""OpenAI-compatible prompt planning and iterative QA."""
import json
import urllib.request
import urllib.error
from .config import PROVIDER
from .video.schema import VideoPlan

SYSTEM_PROMPT = r'''You are the storyboard director for a polished 2D/2.5D animated explainer.
Return ONLY valid JSON matching this schema:
{
 "title":"...", "language":"fa|en|...", "width":1280,"height":720,"fps":24,
 "style":"...", "narration_full":"...",
 "scenes":[{"id":"s01","narration":"spoken text with pronunciation marks only when useful",
 "subtitle":"clean subtitle WITHOUT optional diacritics", "visual":"concrete visual direction",
 "duration":4.0,"camera":"pan-left|pan-right|push-in|pull-out|static|tilt-up|track",
 "palette":"midnight|dawn|warm|cool|earth", "objects":["sun","cloud","rain","ocean"],"sound":"..."}]
}
Rules: create a coherent sequence of distinct shots. Never repeat a scene merely to fill narration.
Do not repeat the same visual subject/camera move in adjacent scenes unless continuity requires it.
Avoid repeated zooms on one static image. Every scene must contain a new visual event or meaningful state change.
Use rich layered compositions, varied shapes, depth, restrained color, and small animated details.
Keep subtitles free of diacritics. Narration may contain correct pronunciation marks where ambiguity matters.
Do not make claims unsupported by the user's prompt. Choose 4-8 scenes for a short 20-40 second video.
'''

def _chat_with_provider(messages: list[dict], temperature: float, provider) -> str:
    if not provider.api_key:
        raise RuntimeError("API key is empty. Set AVS_API_KEY in environment or config.py.")
    payload = json.dumps({"model": provider.model, "messages": messages,
                          "temperature": temperature, "response_format": {"type": "json_object"}}).encode()
    req = urllib.request.Request(
        provider.base_url + "/chat/completions", data=payload,
        headers={"Authorization": f"Bearer {provider.api_key}", "Content-Type": "application/json"},
        method="POST")
    try:
        with urllib.request.urlopen(req, timeout=provider.timeout_seconds) as response:
            result = json.loads(response.read().decode("utf-8"))
        return result["choices"][0]["message"]["content"]
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:1200]
        raise RuntimeError(f"Provider returned HTTP {exc.code}: {detail}") from exc


def _chat(messages: list[dict], temperature: float = 0.25, provider=None) -> str:
    provider = provider or PROVIDER
    try:
        return _chat_with_provider(messages, temperature, provider)
    except Exception as primary_error:
        if not (provider.fallback_base_url and provider.fallback_api_key and provider.fallback_model):
            raise
        from .config import ProviderConfig
        fallback = ProviderConfig(
            base_url=provider.fallback_base_url,
            api_key=provider.fallback_api_key,
            model=provider.fallback_model,
            timeout_seconds=provider.timeout_seconds,
        )
        try:
            return _chat_with_provider(messages, temperature, fallback)
        except Exception as fallback_error:
            raise RuntimeError(
                f"Primary and fallback providers failed. Primary: {primary_error}; fallback: {fallback_error}"
            ) from fallback_error

def create_plan(prompt: str, passes: int = 2, provider=None) -> VideoPlan:
    """Plan, then run whole-plan QA passes; source files are never rewritten."""
    raw = _chat([{"role": "system", "content": SYSTEM_PROMPT}, {"role": "user", "content": prompt}], provider=provider)
    data = json.loads(raw)
    for _ in range(max(0, passes)):
        qa = _chat([
            {"role": "system", "content": SYSTEM_PROMPT + "\nYou are now a strict storyboard QA editor. Return the corrected complete JSON."},
            {"role": "user", "content": "Review the ENTIRE plan. Fix timing gaps, duplicated shots, mismatched narration/subtitles, missing objects, weak visual specificity, and scene continuity. Preserve intent.\n" + json.dumps(data, ensure_ascii=False)}
        ], provider=provider)
        data = json.loads(qa)
    plan = VideoPlan.from_dict(data)
    validate_plan(plan)
    return plan

def validate_plan(plan: VideoPlan) -> None:
    if not plan.scenes:
        raise ValueError("The storyboard contains no scenes.")
    if not (320 <= plan.width <= 3840 and 240 <= plan.height <= 2160):
        raise ValueError("Unsupported video dimensions.")
    seen = set()
    for scene in plan.scenes:
        if scene.duration < 1 or scene.duration > 30:
            raise ValueError(f"Scene {scene.id}: duration must be between 1 and 30 seconds.")
        signature = (scene.visual.strip().lower(), scene.camera)
        if signature in seen:
            raise ValueError(f"Scene {scene.id}: duplicated visual and camera combination.")
        seen.add(signature)
        if not scene.subtitle.strip():
            raise ValueError(f"Scene {scene.id}: subtitle is empty.")
