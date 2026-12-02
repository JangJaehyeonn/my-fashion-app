"""FR-34 (1): per-task model names come from AI_MODEL_* (defaults = the models used before). OpenAI is mocked."""

from __future__ import annotations

import asyncio
from collections.abc import Callable, Coroutine
from types import SimpleNamespace
from typing import Any

import pytest

from app.core import config
from app.schemas.outfit import ClosetRecommendRequest, SituationRecommendRequest
from app.schemas.purchase import PurchaseExplainRequest
from app.services import clothes_service, diagnosis_service, purchase_service, recommend_service

ENV_BY_FIELD: dict[str, str] = {
    "ai_model_classify": "AI_MODEL_CLASSIFY",
    "ai_model_select": "AI_MODEL_SELECT",
    "ai_model_reason": "AI_MODEL_REASON",
    "ai_model_diagnosis": "AI_MODEL_DIAGNOSIS",
}
PREVIOUS_MODELS: dict[str, str] = {
    "ai_model_classify": "gpt-4o-mini",
    "ai_model_select": "gpt-4o-mini",
    "ai_model_reason": "gpt-4o-mini",
    "ai_model_diagnosis": "gpt-4o",
}
WEATHER: dict[str, Any] = {"temperature": 12.0, "condition": "맑음"}


class Stop(Exception):
    """Raised by the fake OpenAI call once the request is recorded; the response is not under test here."""


def classify() -> Coroutine[Any, Any, Any]:
    return clothes_service.classify_clothes_image(b"img", "image/jpeg")


def diagnose() -> Coroutine[Any, Any, Any]:
    return diagnosis_service.diagnose_outfit_image(b"img", "image/jpeg")


def select_closet() -> Coroutine[Any, Any, Any]:
    request = ClosetRecommendRequest(weather=WEATHER, situation="출근",
                                     clothes=[{"id": "t1", "category": "TOP"}, {"id": "b1", "category": "BOTTOM"}])
    return recommend_service.recommend_outfit_by_closet(request)


def select_situation() -> Coroutine[Any, Any, Any]:
    return recommend_service.recommend_outfit_by_situation(SituationRecommendRequest(weather=WEATHER, situation="출근"))


def reason() -> Coroutine[Any, Any, Any]:
    request = PurchaseExplainRequest.model_validate({
        "item": {"category": "TOP", "color": "블랙", "name": "블랙 후드"}, "verdict": "BUY", "plus": 2,
        "comboCountBefore": 1, "comboCountAfter": 3, "similar": [], "distribution": {"TOP": 1}, "candidates": [],
    })
    return purchase_service.explain_purchase(request)


# (settings field, OpenAI client the service uses, call)
TASKS: list[tuple[str, Any, Callable[[], Coroutine[Any, Any, Any]]]] = [
    ("ai_model_classify", clothes_service.client, classify),
    ("ai_model_select", recommend_service.client, select_closet),
    ("ai_model_select", recommend_service.client, select_situation),
    ("ai_model_reason", purchase_service.client, reason),
    ("ai_model_diagnosis", diagnosis_service.client, diagnose),
]
TASK_IDS = ["classify", "select-closet", "select-situation", "reason", "diagnosis"]


def settings_from_env(monkeypatch: pytest.MonkeyPatch, env: dict[str, str]) -> config.Settings:
    for name in ENV_BY_FIELD.values():
        monkeypatch.delenv(name, raising=False)
    for name, value in env.items():
        monkeypatch.setenv(name, value)
    return config.Settings(_env_file=None)


def sent_model(monkeypatch: pytest.MonkeyPatch, loaded: config.Settings, client: Any,
               call: Callable[[], Coroutine[Any, Any, Any]]) -> str:
    """Runs the service with `loaded` model settings and returns the model name passed to OpenAI."""
    for field in ENV_BY_FIELD:
        monkeypatch.setattr(config.settings, field, getattr(loaded, field))
    sent: list[str] = []

    async def create(**kwargs: Any) -> SimpleNamespace:
        sent.append(kwargs["model"])
        raise Stop

    monkeypatch.setattr(client.chat.completions, "create", create)
    with pytest.raises(Stop):
        asyncio.run(call())
    return sent[0]


def test_defaults_are_the_models_used_before(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {})
    for field, model in PREVIOUS_MODELS.items():
        assert getattr(loaded, field) == model


def test_blank_values_fall_back_to_defaults(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {name: "  " for name in ENV_BY_FIELD.values()})
    for field, model in PREVIOUS_MODELS.items():
        assert getattr(loaded, field) == model


@pytest.mark.parametrize(("field", "client", "call"), TASKS, ids=TASK_IDS)
def test_without_env_the_previous_model_is_called(monkeypatch: pytest.MonkeyPatch, field: str, client: Any,
                                                  call: Callable[[], Coroutine[Any, Any, Any]]) -> None:
    loaded = settings_from_env(monkeypatch, {})
    assert sent_model(monkeypatch, loaded, client, call) == PREVIOUS_MODELS[field]


@pytest.mark.parametrize(("field", "client", "call"), TASKS, ids=TASK_IDS)
def test_env_value_is_the_model_called(monkeypatch: pytest.MonkeyPatch, field: str, client: Any,
                                       call: Callable[[], Coroutine[Any, Any, Any]]) -> None:
    env = {name: f"model-for-{name.lower()}" for name in ENV_BY_FIELD.values()}
    loaded = settings_from_env(monkeypatch, env)
    assert sent_model(monkeypatch, loaded, client, call) == f"model-for-{ENV_BY_FIELD[field].lower()}"


def test_each_task_reads_only_its_own_variable(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {"AI_MODEL_CLASSIFY": "gpt-4.1-mini"})
    assert loaded.ai_model_classify == "gpt-4.1-mini"
    assert sent_model(monkeypatch, loaded, clothes_service.client, classify) == "gpt-4.1-mini"
    assert sent_model(monkeypatch, loaded, diagnosis_service.client, diagnose) == "gpt-4o"
    assert sent_model(monkeypatch, loaded, purchase_service.client, reason) == "gpt-4o-mini"
