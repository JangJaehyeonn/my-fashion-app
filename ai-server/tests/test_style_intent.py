"""FR-51: POST /ai/style-intent. The LLM call is replaced by a mock — no real AI is called."""

from __future__ import annotations

import json
import logging
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.routers import style_intent as style_intent_router
from app.schemas.style_intent import StyleIntentRequest
from app.services import style_intent_service
from app.services.vton_style import STYLE_INSTRUCTIONS

ALL = list(STYLE_INSTRUCTIONS)


@pytest.fixture()
def calls(monkeypatch: pytest.MonkeyPatch) -> list[dict[str, Any]]:
    recorded: list[dict[str, Any]] = [{"output": json.dumps({"options": ["SLEEVES_ROLLED"]})}]

    async def complete(model: str, user: str, **kwargs: Any) -> str:
        recorded.append({"model": model, "user": user, **kwargs})
        output = recorded[0]["output"]
        if isinstance(output, Exception):
            raise output
        return str(output)

    monkeypatch.setattr(style_intent_service, "complete", complete)
    return recorded


@pytest.fixture()
def client() -> TestClient:
    app = FastAPI()
    app.include_router(style_intent_router.router)
    return TestClient(app)


def test_returns_only_allowed_values(client: TestClient, calls: list[dict[str, Any]]) -> None:
    calls[0]["output"] = json.dumps({"options": ["HAT_ON", "PANTS_CUFFED", 3, "SLEEVES_ROLLED"]})
    res = client.post("/ai/style-intent", json={"text": "시원하게 입을래", "allowed": ALL})
    assert res.status_code == 200, res.text
    assert res.json() == {"options": ["SLEEVES_ROLLED", "PANTS_CUFFED"]}


def test_value_outside_request_allowed_list_is_dropped(client: TestClient, calls: list[dict[str, Any]]) -> None:
    calls[0]["output"] = json.dumps({"options": ["TOP_TUCKED_IN", "SLEEVES_ROLLED"]})
    res = client.post("/ai/style-intent", json={"text": "깔끔하게", "allowed": ["SLEEVES_ROLLED", "SLEEVES_LONG"]})
    assert res.json() == {"options": ["SLEEVES_ROLLED"]}
    prompt = calls[1]["user"]
    assert "SLEEVES_LONG" in prompt and "TOP_TUCKED_IN" not in prompt


def test_one_per_group_later_wins(client: TestClient, calls: list[dict[str, Any]]) -> None:
    calls[0]["output"] = json.dumps({"options": ["TOP_TUCKED_IN", "TOP_UNTUCKED"]})
    res = client.post("/ai/style-intent", json={"text": "편하게", "allowed": ALL})
    assert res.json() == {"options": ["TOP_UNTUCKED"]}


def test_prompt_and_model(client: TestClient, calls: list[dict[str, Any]]) -> None:
    client.post("/ai/style-intent", json={"text": "셔츠 깔끔하게", "allowed": ALL})
    sent = calls[1]
    assert sent["model"] == "gpt-4o-mini"
    assert sent["json_mode"] is True
    assert "<<<셔츠 깔끔하게>>>" in sent["user"]
    assert all(name in sent["user"] for name in ALL)


@pytest.mark.parametrize("output", ["not json", json.dumps(["list"]), json.dumps({"options": "TOP_TUCKED_IN"})])
def test_unusable_output_is_502(client: TestClient, calls: list[dict[str, Any]], output: str) -> None:
    calls[0]["output"] = output
    res = client.post("/ai/style-intent", json={"text": "편하게", "allowed": ALL})
    assert res.status_code == 502


@pytest.mark.parametrize("text", ["", "가" * 61])
def test_text_length_is_422(client: TestClient, calls: list[dict[str, Any]], text: str) -> None:
    res = client.post("/ai/style-intent", json={"text": text, "allowed": ALL})
    assert res.status_code == 422
    assert len(calls) == 1  # model not called


def test_sentence_not_logged(
    client: TestClient, calls: list[dict[str, Any]], caplog: pytest.LogCaptureFixture
) -> None:
    calls[0]["output"] = "not json"
    with caplog.at_level(logging.DEBUG):
        client.post("/ai/style-intent", json={"text": "비밀문장입니다", "allowed": ALL})
    assert "비밀문장" not in caplog.text
    assert "비밀문장" not in repr(StyleIntentRequest(text="비밀문장", allowed=ALL))
    assert "비밀문장" not in str(StyleIntentRequest(text="비밀문장", allowed=ALL))


def test_no_known_candidates_skips_model(client: TestClient, calls: list[dict[str, Any]]) -> None:
    res = client.post("/ai/style-intent", json={"text": "편하게", "allowed": ["HAT_ON"]})
    assert res.json() == {"options": []}
    assert len(calls) == 1
