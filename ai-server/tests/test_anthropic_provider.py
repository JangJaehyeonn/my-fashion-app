"""FR-35: claude- models go to the Anthropic Messages API. Both SDKs are mocked; no real API is called."""

from __future__ import annotations

import base64
import json
import os
import subprocess
import sys
from collections.abc import Callable
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import anthropic
import httpx
import httpx2
import openai
import pytest
from fastapi.testclient import TestClient

from app.core import config
from app.main import app
from app.services import embedding_service, llm

AI_SERVER_ROOT = Path(__file__).resolve().parent.parent
CLAUDE = "claude-haiku-5-5"
IMAGE = b"\x89PNG-fake-image"

CLASSIFY_OUTPUT = {"category": "top", "color": "네이비", "name": "네이비 옥스포드 셔츠", "fit": "레귤러",
                   "material": "unknown", "pattern": "무지", "season": "spring"}
SELECT_OUTPUT = {"outfits": [{"items": ["C1", "C2"], "reason": "무난해요", "style_tag": "캐주얼"}]}
REASON_OUTPUT = {"picks": [], "headline": "코디가 늘어나요", "reasons": ["a", "b", "c"], "gap": "", "similarNotes": []}
DIAGNOSIS_OUTPUT = {"score": 80, "feedback": "좋아요", "similar_styles": []}

SELECT_REQUEST = {"weather": {"temperature": 12.0, "condition": "맑음"}, "situation": "출근",
                  "clothes": [{"id": "t1", "category": "TOP"}, {"id": "b1", "category": "BOTTOM"}]}
REASON_REQUEST = {"item": {"category": "TOP", "color": "블랙", "name": "블랙 후드"}, "verdict": "BUY", "plus": 2,
                  "comboCountBefore": 1, "comboCountAfter": 3, "similar": [], "distribution": {"TOP": 1},
                  "candidates": []}


def post_classify(client: TestClient) -> httpx.Response:
    return client.post("/ai/clothes/classify", files={"image": ("a.png", IMAGE, "image/png")})


def post_select(client: TestClient) -> httpx.Response:
    return client.post("/ai/outfits/recommend/closet", json=SELECT_REQUEST)


def post_reason(client: TestClient) -> httpx.Response:
    return client.post("/ai/purchase-check/explain", json=REASON_REQUEST)


def post_diagnosis(client: TestClient) -> httpx.Response:
    return client.post("/ai/diagnosis", files={"image": ("a.jpg", IMAGE, "image/jpeg")})


# (settings field, endpoint call, valid model output)
TASKS: list[tuple[str, Callable[[TestClient], httpx.Response], dict[str, Any]]] = [
    ("ai_model_classify", post_classify, CLASSIFY_OUTPUT),
    ("ai_model_select", post_select, SELECT_OUTPUT),
    ("ai_model_reason", post_reason, REASON_OUTPUT),
    ("ai_model_diagnosis", post_diagnosis, DIAGNOSIS_OUTPUT),
]
TASK_IDS = ["classify", "select", "reason", "diagnosis"]


class FakeAnthropic:
    """Stands in for AsyncAnthropic: records messages.create kwargs and returns `text` or raises `error`."""

    def __init__(self, text: str = "", error: Exception | None = None) -> None:
        self.calls: list[dict[str, Any]] = []
        self.text = text
        self.error = error
        self.messages = SimpleNamespace(create=self._create)

    async def _create(self, **kwargs: Any) -> SimpleNamespace:
        self.calls.append(kwargs)
        if self.error is not None:
            raise self.error
        return SimpleNamespace(content=[SimpleNamespace(type="text", text=self.text)], stop_reason="end_turn")


class FakeOpenAIChat:
    def __init__(self, text: str = "", error: Exception | None = None) -> None:
        self.calls: list[dict[str, Any]] = []
        self.text = text
        self.error = error

    async def create(self, **kwargs: Any) -> SimpleNamespace:
        self.calls.append(kwargs)
        if self.error is not None:
            raise self.error
        message = SimpleNamespace(content=self.text)
        return SimpleNamespace(choices=[SimpleNamespace(message=message, finish_reason="stop")])


@pytest.fixture()
def use_models(monkeypatch: pytest.MonkeyPatch) -> Callable[[str], None]:
    def apply(model: str) -> None:
        for field in config.MODEL_ENV_NAMES:
            monkeypatch.setattr(config.settings, field, model)

    return apply


@pytest.fixture()
def http() -> TestClient:
    return TestClient(app, raise_server_exceptions=False)


def install_anthropic(monkeypatch: pytest.MonkeyPatch, fake: FakeAnthropic) -> None:
    monkeypatch.setattr(llm, "_anthropic_client", fake)


def install_openai(monkeypatch: pytest.MonkeyPatch, fake: FakeOpenAIChat) -> None:
    monkeypatch.setattr(llm.openai_client.chat.completions, "create", fake.create)


def forbid_anthropic_construction(monkeypatch: pytest.MonkeyPatch) -> None:
    def fail(*_: Any, **__: Any) -> None:
        raise AssertionError("Anthropic client must not be created")

    monkeypatch.setattr(llm, "_anthropic_client", None)
    monkeypatch.setattr(anthropic, "AsyncAnthropic", fail)


# --- 1. classify via Anthropic with an image block ---------------------------------------------------------------

def test_claude_classify_sends_base64_image_block_and_maps_response(
        monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient) -> None:
    use_models("gpt-4o-mini")
    monkeypatch.setattr(config.settings, "ai_model_classify", CLAUDE)
    fake = FakeAnthropic(text="```json\n" + json.dumps(CLASSIFY_OUTPUT, ensure_ascii=False) + "\n```")
    install_anthropic(monkeypatch, fake)
    openai_chat = FakeOpenAIChat(error=AssertionError("OpenAI must not be called"))
    install_openai(monkeypatch, openai_chat)

    res = post_classify(http)

    assert res.status_code == 200, res.text
    assert res.json() == {"category": "TOP", "color": "네이비", "name": "네이비 옥스포드 셔츠", "fit": "레귤러",
                          "material": None, "pattern": "무지", "season": "SPRING"}
    assert openai_chat.calls == []
    call = fake.calls[0]
    assert call["model"] == CLAUDE
    assert call["max_tokens"] == 300
    blocks = call["messages"][0]["content"]
    image_block = next(b for b in blocks if b["type"] == "image")
    assert image_block["source"] == {"type": "base64", "media_type": "image/png",
                                     "data": base64.b64encode(IMAGE).decode()}
    assert any(b["type"] == "text" and "JSON" in b["text"] for b in blocks)


def test_complete_passes_system_prompt_to_anthropic(monkeypatch: pytest.MonkeyPatch) -> None:
    import asyncio

    fake = FakeAnthropic(text="ok")
    install_anthropic(monkeypatch, fake)
    assert asyncio.run(llm.complete(CLAUDE, "사용자", system="시스템", max_tokens=10)) == "ok"
    assert fake.calls[0]["system"] == "시스템"
    assert fake.calls[0]["messages"] == [{"role": "user", "content": [{"type": "text", "text": "사용자"}]}]


@pytest.mark.parametrize(("field", "call", "output"), TASKS, ids=TASK_IDS)
def test_every_task_routes_claude_models_to_anthropic(
        monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient,
        field: str, call: Callable[[TestClient], httpx.Response], output: dict[str, Any]) -> None:
    use_models(CLAUDE)
    fake = FakeAnthropic(text=json.dumps(output, ensure_ascii=False))
    install_anthropic(monkeypatch, fake)
    install_openai(monkeypatch, FakeOpenAIChat(error=AssertionError("OpenAI must not be called")))

    res = call(http)

    assert res.status_code == 200, res.text
    assert [c["model"] for c in fake.calls] == [CLAUDE]


# --- 2. no claude- model: no Anthropic client, no key needed -----------------------------------------------------

def settings_from_env(monkeypatch: pytest.MonkeyPatch, env: dict[str, str]) -> config.Settings:
    for name in [*config.MODEL_ENV_NAMES.values(), "ANTHROPIC_API_KEY"]:
        monkeypatch.delenv(name, raising=False)
    for name, value in env.items():
        monkeypatch.setenv(name, value)
    return config.Settings(_env_file=None)


def test_openai_models_load_without_anthropic_key(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {"AI_MODEL_CLASSIFY": "gpt-4.1-mini"})
    assert loaded.anthropic_api_key is None
    assert loaded.claude_model_env_names() == []


@pytest.mark.parametrize(("field", "call", "output"), TASKS, ids=TASK_IDS)
def test_openai_models_never_create_anthropic_client(
        monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient,
        field: str, call: Callable[[TestClient], httpx.Response], output: dict[str, Any]) -> None:
    use_models("gpt-4o-mini")
    forbid_anthropic_construction(monkeypatch)
    openai_chat = FakeOpenAIChat(text=json.dumps(output, ensure_ascii=False))
    install_openai(monkeypatch, openai_chat)

    res = call(http)

    assert res.status_code == 200, res.text
    assert [c["model"] for c in openai_chat.calls] == ["gpt-4o-mini"]
    assert llm._anthropic_client is None


def start_server(env_overrides: dict[str, str], tmp_path: Path) -> subprocess.CompletedProcess[str]:
    """Imports app.main in a fresh interpreter (what uvicorn does at startup), with no .env file in cwd."""
    env = {k: v for k, v in os.environ.items()
           if k not in {"ANTHROPIC_API_KEY", *config.MODEL_ENV_NAMES.values()}}
    env.update({"OPENAI_API_KEY": "test-not-a-real-key", "WEATHER_API_KEY": "test-not-a-real-key",
                "PYTHONPATH": str(AI_SERVER_ROOT)})
    env.update(env_overrides)
    return subprocess.run([sys.executable, "-c", "import app.main"], cwd=tmp_path, env=env,
                          capture_output=True, text=True, timeout=60)


def test_server_starts_without_anthropic_key_when_no_claude_model(tmp_path: Path) -> None:
    result = start_server({}, tmp_path)
    assert result.returncode == 0, result.stderr


# --- 3. claude- model without key: stop at startup naming the variables ------------------------------------------

def test_claude_model_without_key_fails_settings(monkeypatch: pytest.MonkeyPatch) -> None:
    with pytest.raises(ValueError) as error:
        settings_from_env(monkeypatch, {"AI_MODEL_REASON": "claude-sonnet-5-5", "ANTHROPIC_API_KEY": "  "})
    message = str(error.value)
    assert "ANTHROPIC_API_KEY" in message
    assert "AI_MODEL_REASON" in message
    assert "AI_MODEL_CLASSIFY" not in message


def test_claude_model_with_key_loads(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {"AI_MODEL_CLASSIFY": CLAUDE, "ANTHROPIC_API_KEY": "test-not-a-real-key"})
    assert loaded.claude_model_env_names() == ["AI_MODEL_CLASSIFY"]


def test_server_stops_at_startup_without_anthropic_key(tmp_path: Path) -> None:
    result = start_server({"AI_MODEL_CLASSIFY": CLAUDE, "AI_MODEL_DIAGNOSIS": "claude-sonnet-5-5"}, tmp_path)
    assert result.returncode != 0
    assert "ANTHROPIC_API_KEY" in result.stderr
    assert "AI_MODEL_CLASSIFY, AI_MODEL_DIAGNOSIS" in result.stderr
    assert "환경 변수" in result.stderr


# --- 4. Anthropic failures answer exactly like OpenAI failures ---------------------------------------------------

def anthropic_status_error(cls: type[anthropic.APIStatusError], status: int) -> anthropic.APIStatusError:
    request = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    return cls("fail", response=httpx2.Response(status, request=request), body=None)


def anthropic_errors() -> list[Exception]:
    request = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    return [
        anthropic.APITimeoutError(request=request),
        anthropic_status_error(anthropic.BadRequestError, 400),
        anthropic_status_error(anthropic.RateLimitError, 429),
        anthropic_status_error(anthropic.InternalServerError, 500),
    ]


ANTHROPIC_ERROR_IDS = ["timeout", "4xx", "rate-limit", "5xx"]


def openai_failure() -> openai.APIError:
    request = httpx.Request("POST", "https://api.openai.com/v1/chat/completions")
    return openai.APITimeoutError(request=request)


def response_for(monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient,
                 call: Callable[[TestClient], httpx.Response], model: str,
                 openai_chat: FakeOpenAIChat, fake_anthropic: FakeAnthropic) -> tuple[int, str]:
    use_models(model)
    install_openai(monkeypatch, openai_chat)
    install_anthropic(monkeypatch, fake_anthropic)
    res = call(http)
    return res.status_code, res.text


@pytest.mark.parametrize("error_index", range(4), ids=ANTHROPIC_ERROR_IDS)
@pytest.mark.parametrize(("field", "call", "output"), TASKS, ids=TASK_IDS)
def test_anthropic_call_failure_matches_openai_failure(
        monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient,
        field: str, call: Callable[[TestClient], httpx.Response], output: dict[str, Any], error_index: int) -> None:
    unused = FakeAnthropic(error=AssertionError("unused"))
    expected = response_for(monkeypatch, use_models, http, call, "gpt-4o-mini",
                            FakeOpenAIChat(error=openai_failure()), unused)
    fake = FakeAnthropic(error=anthropic_errors()[error_index])
    actual = response_for(monkeypatch, use_models, http, call, CLAUDE,
                          FakeOpenAIChat(error=AssertionError("unused")), fake)

    assert expected[0] >= 500
    assert actual == expected
    assert len(fake.calls) == 1


@pytest.mark.parametrize("bad_output", ["", "이건 JSON이 아니에요"], ids=["empty", "not-json"])
@pytest.mark.parametrize(("field", "call", "output"), TASKS, ids=TASK_IDS)
def test_anthropic_parse_failure_matches_openai_parse_failure(
        monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient,
        field: str, call: Callable[[TestClient], httpx.Response], output: dict[str, Any], bad_output: str) -> None:
    unused = FakeAnthropic(error=AssertionError("unused"))
    expected = response_for(monkeypatch, use_models, http, call, "gpt-4o-mini", FakeOpenAIChat(text=bad_output), unused)
    actual = response_for(monkeypatch, use_models, http, call, CLAUDE,
                          FakeOpenAIChat(error=AssertionError("unused")), FakeAnthropic(text=bad_output))

    assert expected[0] >= 500
    assert actual == expected


# --- 5. embeddings stay on OpenAI ---------------------------------------------------------------------------------

def test_embedding_uses_openai_even_when_every_task_is_claude(
        monkeypatch: pytest.MonkeyPatch, use_models: Callable[[str], None], http: TestClient) -> None:
    use_models(CLAUDE)
    forbid_anthropic_construction(monkeypatch)
    sent: list[dict[str, Any]] = []

    async def create(**kwargs: Any) -> SimpleNamespace:
        sent.append(kwargs)
        return SimpleNamespace(data=[SimpleNamespace(index=0, embedding=[0.0] * embedding_service.EMBEDDING_DIMENSIONS)])

    monkeypatch.setattr(llm.openai_client.embeddings, "create", create)

    res = http.post("/ai/embed", json={"text": "상의 네이비 울 니트"})

    assert res.status_code == 200, res.text
    assert embedding_service.client is llm.openai_client
    assert [c["model"] for c in sent] == ["text-embedding-3-small"]
    assert llm._anthropic_client is None
