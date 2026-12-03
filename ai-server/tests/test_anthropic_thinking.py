"""Claude models think by default and thinking counts toward max_tokens; short tasks must turn it off."""

from __future__ import annotations

import asyncio
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import llm


class RecordingAnthropic:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        self.messages = SimpleNamespace(create=self._create)

    async def _create(self, **kwargs: Any) -> SimpleNamespace:
        self.calls.append(kwargs)
        return SimpleNamespace(content=[SimpleNamespace(type="text", text="ok")], stop_reason="end_turn")


def call(monkeypatch: pytest.MonkeyPatch, model: str, max_tokens: int = 300) -> dict[str, Any]:
    fake = RecordingAnthropic()
    monkeypatch.setattr(llm, "_anthropic_client", fake)
    assert asyncio.run(llm.complete(model, "분류해 줘", max_tokens=max_tokens)) == "ok"
    return fake.calls[0]


def test_haiku_disables_thinking_and_keeps_max_tokens(monkeypatch: pytest.MonkeyPatch) -> None:
    kwargs = call(monkeypatch, "claude-haiku-5-5")
    assert kwargs["extra_body"] == {"thinking": {"type": "disabled"}}
    assert kwargs["max_tokens"] == 300


def test_sonnet_uses_between_tools_and_keeps_max_tokens(monkeypatch: pytest.MonkeyPatch) -> None:
    kwargs = call(monkeypatch, "claude-sonnet-5-5", max_tokens=600)
    assert kwargs["extra_body"] == {"thinking": {"type": "between_tools"}}
    assert kwargs["max_tokens"] == 600


def test_other_claude_model_keeps_default_thinking_with_headroom(monkeypatch: pytest.MonkeyPatch) -> None:
    kwargs = call(monkeypatch, "claude-opus-5-5")
    assert "extra_body" not in kwargs
    assert kwargs["max_tokens"] == 300 + llm.THINKING_HEADROOM_TOKENS
