"""Regression tests for provider failover in storyboard planning."""
from types import SimpleNamespace

import pytest

from app import prompt_engine


def make_provider(**overrides):
    values = {
        "base_url": "https://primary.example/v1",
        "api_key": "primary-test-key",
        "model": "primary-model",
        "timeout_seconds": 17,
        "fallback_base_url": "https://backup.example/v1",
        "fallback_api_key": "backup-test-key",
        "fallback_model": "backup-model",
    }
    values.update(overrides)
    return SimpleNamespace(**values)


def test_chat_uses_primary_provider_when_it_succeeds(monkeypatch):
    provider = make_provider()
    calls = []

    def fake_chat(messages, temperature, selected_provider):
        calls.append(selected_provider)
        return '{"ok": true}'

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    result = prompt_engine._chat([{"role": "user", "content": "hello"}], provider=provider)

    assert result == '{"ok": true}'
    assert calls == [provider]


def test_chat_fails_over_to_backup_after_primary_error(monkeypatch):
    provider = make_provider()
    calls = []

    def fake_chat(messages, temperature, selected_provider):
        calls.append(selected_provider)
        if selected_provider is provider:
            raise RuntimeError("primary unavailable")
        return '{"from": "backup"}'

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    result = prompt_engine._chat([{"role": "user", "content": "hello"}], provider=provider)

    assert result == '{"from": "backup"}'
    assert len(calls) == 2
    assert calls[0] is provider
    assert calls[1].base_url == "https://backup.example/v1"
    assert calls[1].api_key == "backup-test-key"
    assert calls[1].model == "backup-model"
    assert calls[1].timeout_seconds == 17


@pytest.mark.parametrize(
    "missing_field",
    ["fallback_base_url", "fallback_api_key", "fallback_model"],
)
def test_chat_does_not_attempt_incomplete_backup(monkeypatch, missing_field):
    provider = make_provider(**{missing_field: ""})
    calls = []

    def fake_chat(messages, temperature, selected_provider):
        calls.append(selected_provider)
        raise RuntimeError("primary unavailable")

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    with pytest.raises(RuntimeError, match="primary unavailable"):
        prompt_engine._chat([{"role": "user", "content": "hello"}], provider=provider)

    assert calls == [provider]


def test_chat_reports_both_provider_errors(monkeypatch):
    provider = make_provider()

    def fake_chat(messages, temperature, selected_provider):
        if selected_provider is provider:
            raise RuntimeError("primary unavailable")
        raise RuntimeError("backup rejected request")

    monkeypatch.setattr(prompt_engine, "_chat_with_provider", fake_chat)

    with pytest.raises(RuntimeError) as error:
        prompt_engine._chat([{"role": "user", "content": "hello"}], provider=provider)

    message = str(error.value)
    assert "Primary and fallback providers failed" in message
    assert "primary unavailable" in message
    assert "backup rejected request" in message
