"""Provider settings. Edit the three values below for a quick local setup.
For shared builds, prefer environment variables and never commit real secrets.
"""
import os
from dataclasses import dataclass

# User-editable provider block:
API_BASE_URL = "https://api.openai.com/v1"
API_KEY = "PASTE_YOUR_API_KEY_HERE"
MODEL_NAME = "gpt-4o-mini"

@dataclass
class ProviderConfig:
    base_url: str = os.getenv("AVS_API_BASE_URL", API_BASE_URL).rstrip("/")
    api_key: str = os.getenv("AVS_API_KEY", API_KEY)
    model: str = os.getenv("AVS_MODEL", MODEL_NAME)
    timeout_seconds: int = int(os.getenv("AVS_API_TIMEOUT", "90"))
    fallback_base_url: str = os.getenv("AVS_FALLBACK_API_BASE_URL", "").rstrip("/")
    fallback_api_key: str = os.getenv("AVS_FALLBACK_API_KEY", "")
    fallback_model: str = os.getenv("AVS_FALLBACK_MODEL", "")

PROVIDER = ProviderConfig()
