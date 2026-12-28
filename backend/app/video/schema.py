from dataclasses import dataclass, field, asdict
from typing import Any

@dataclass
class Scene:
    id: str
    narration: str
    subtitle: str
    visual: str
    duration: float = 4.0
    camera: str = "static"
    palette: str = "midnight"
    objects: list[str] = field(default_factory=list)
    sound: str = ""

@dataclass
class VideoPlan:
    title: str
    language: str
    width: int
    height: int
    fps: int
    scenes: list[Scene]
    narration_full: str = ""
    style: str = "cinematic editorial illustration"

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "VideoPlan":
        scenes = [Scene(**s) for s in data.get("scenes", [])]
        return cls(
            title=data.get("title", "Untitled"),
            language=data.get("language", "fa"),
            width=int(data.get("width", 1280)),
            height=int(data.get("height", 720)),
            fps=int(data.get("fps", 24)),
            scenes=scenes,
            narration_full=data.get("narration_full", ""),
            style=data.get("style", "cinematic editorial illustration"),
        )
