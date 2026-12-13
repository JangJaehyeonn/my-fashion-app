"""FR-30 bug #153: the recommendation prompt gets a whole-degree temperature, like the app's weather card."""

from __future__ import annotations

import asyncio
import json
from types import SimpleNamespace
from typing import Any

import pytest

from app.schemas.outfit import ClosetRecommendRequest, SituationRecommendRequest
from app.services import recommend_service
from app.services.recommend_service import display_temperature

CLOTHES: list[dict[str, Any]] = [
    {"id": "knit", "category": "TOP", "color": "네이비", "name": "네이비 니트"},
    {"id": "slacks", "category": "BOTTOM", "color": "블랙", "name": "블랙 슬랙스"},
]


@pytest.fixture()
def prompts(monkeypatch: pytest.MonkeyPatch) -> list[str]:
    seen: list[str] = []

    async def create(**kwargs: Any) -> SimpleNamespace:
        seen.append(kwargs["messages"][0]["content"])
        message = SimpleNamespace(content=json.dumps({"outfits": []}))
        return SimpleNamespace(choices=[SimpleNamespace(message=message)])

    monkeypatch.setattr(recommend_service.client.chat.completions, "create", create)
    return seen


@pytest.mark.parametrize(
    ("value", "expected"),
    [(6.91, 7), (6.49, 6), (6.5, 7), (12.0, 12), (0.4, 0), (-2.5, -2), (-2.51, -3)],
)
def test_display_temperature_rounds_half_up(value: float, expected: int) -> None:
    assert display_temperature(value) == expected


def test_closet_prompt_has_whole_degree_temperature(prompts: list[str]) -> None:
    body = {"weather": {"temperature": 6.91, "condition": "맑음"}, "situation": "DAILY", "clothes": CLOTHES}

    asyncio.run(recommend_service.recommend_outfit_by_closet(ClosetRecommendRequest.model_validate(body)))

    assert "- 기온: 7°C" in prompts[0]
    assert "6.91" not in prompts[0]


def test_situation_prompt_has_whole_degree_temperature(prompts: list[str]) -> None:
    body = {"weather": {"temperature": 6.91, "condition": "맑음"}, "situation": "DAILY"}

    asyncio.run(recommend_service.recommend_outfit_by_situation(SituationRecommendRequest.model_validate(body)))

    assert "- 기온: 7°C" in prompts[0]
    assert "6.91" not in prompts[0]
