# AVS 0.3 architecture decisions

## Main flow
1. User submits a natural-language brief in chat.
2. Provider adapter converts it into a structured storyboard JSON.
3. Pronunciation-aware narration and clean subtitle text are stored separately.
4. Whole-plan QA runs over every scene, checking timing, continuity, repeated shots, object completeness, and subtitle cleanliness.
5. A deterministic renderer draws every object on its own transparent layer.
6. Audio adapter synthesizes narration when configured; FFmpeg combines audio and video.
7. The app receives the finished MP4 and stores it in the project library.

## Why not inject and remove source code?
Self-modifying the main `.py` file is brittle: interrupted jobs can corrupt the program, concurrent renders collide, and debugging becomes difficult. Stable modules are imported by a job runner. Per-job JSON plans and temporary frame folders are created and removed; the source tree stays unchanged.

## Clipping and compositing policy
- Each object owns a transparent full-frame layer.
- An object's mask may affect only its own layer.
- Layers are composited in explicit depth order.
- Ocean, moon, moon glow, and reflection are separate objects/layers.
- No object may clear pixels from a sibling layer.
- Shared canvas clipping is prohibited except for an intentional viewport crop.

## Current limitations
- LLM planning requires a configured provider endpoint and API key.
- Persian diacritic correctness is checked with model QA and Unicode normalization, not yet a full authoritative lexical database.
- The current renderer has detailed procedural motifs for sun, moon, clouds, rain, and ocean; arbitrary object classes still need dedicated drawing modules.
- TTS is optional and network-based through the Edge TTS adapter; Android native offline TTS is not yet wired.
- The Kotlin app and Python renderer are not yet connected inside one APK.
