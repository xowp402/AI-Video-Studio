"""Tests for provider failover used by storyboard planning."""
import pytest

from app.config import ProviderConfig
from app import prompt_engine


def configured_provider():
    return ProviderConfig(
        base_url="https://primary.example/v1",
        api_key="primary-test-key",
        model="primary-model",
        timeout_seconds=7,
        fallback_base_url="https://backup.example/v1",
        fallback_api_key="backup-test-key",
        fallback_model="backup-model",
    )


def test_chat_uses_primary_provider_when_it_succeeds(monkeypatch):
    calls = []

    def fake_chat(messages, temperature, provider):
        calls.append(provider.base_url)
        return "primary-response"

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    result = prompt_engine._chat([], provider=configured_provider())

    assert result == "primary-response"
    assert calls == ["https://primary.example/v1"]


def test_chat_fails_over_to_backup_after_primary_error(monkeypatch):
    calls = []

    def fake_chat(messages, temperature, provider):
        calls.append((provider.base_url, provider.api_key, provider.model, provider.timeout_seconds))
        if provider.base_url.startswith("https://primary"):
            raise RuntimeError("primary unavailable")
        return "backup-response"

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    result = prompt_engine._chat([], temperature=0.4, provider=configured_provider())

    assert result == "backup-response"
    assert calls == [
        ("https://primary.example/v1", "primary-test-key", "primary-model", 7),
        ("https://backup.example/v1", "backup-test-key", "backup-model", 7),
    ]


def test_chat_reports_both_errors_when_backup_also_fails(monkeypatch):
    def fake_chat(messages, temperature, provider):
        raise RuntimeError(f"{provider.model} unavailable")

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    with pytest.raises(RuntimeError) as error:
        prompt_engine._chat([], provider=configured_provider())

    message = str(error.value)
    assert "Primary and fallback providers failed" in message
    assert "primary-model unavailable" in message
    assert "backup-model unavailable" in message


def test_chat_does_not_attempt_incomplete_backup(monkeypatch):
    calls = []

    def fake_chat(messages, temperature, provider):
        calls.append(provider.base_url)
        raise RuntimeError("primary unavailable")

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)
    provider = configured_provider()
    provider.fallback_api_key = ""

    with pytest.raises(RuntimeError, match="primary unavailable"):
        prompt_engine._chat([], provider=provider)

    assert calls == ["https://primary.example/v1"]
