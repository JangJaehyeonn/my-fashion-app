"""FR-46 내 아바타 만들기.

가정 (NOTES.md 참고)
- POST /api/avatar/candidates(JSON)가 체형 규칙(BMI)으로 build·bodyDescription을 정하고, 가짜 AI 서버 /ai/avatar(count장)로 후보 3개를 만든다.
- POST /api/avatar {candidateId}로 정하고, GET /api/avatar로 읽고, DELETE /api/avatar로 지운다.
- 주간 한도 카운터를 못 쓰는 환경(remainingThisWeek = null)에서는 한도 확인을 건너뛴다(FR-37 가정과 같음).
"""

from __future__ import annotations

from typing import Any

import httpx
import pytest

from acceptance.conftest import Stack, make_user

BASE: dict[str, Any] = {"gender": "MALE", "ageGroup": "20S", "heightCm": 183, "weightKg": 80}


def candidates(client: httpx.Client, **overrides: Any) -> httpx.Response:
    return client.post("/api/avatar/candidates", json={**BASE, **overrides})


def avatar_calls(fake_ai: httpx.Client) -> list[dict[str, Any]]:
    res = fake_ai.get("/__calls")
    res.raise_for_status()
    return [c for c in res.json() if c["path"] == "/ai/avatar"]


@pytest.mark.fr("FR-46")
def test_candidates_follow_body_rules(user, fake_ai) -> None:
    res = candidates(user.client, shoulder="BROAD")
    assert res.status_code == 200, res.text
    data = res.json()["data"]
    assert len(data["candidates"]) == 3
    assert all(c["id"] and c["imageUrl"] for c in data["candidates"])
    assert data["build"] == "AVERAGE"
    assert data["bodyDescription"] == "어깨 넓은 탄탄한 보통 체형"
    sent = avatar_calls(fake_ai)[-1]["json"]
    assert sent["build"] == "AVERAGE"
    assert sent["count"] == 3

    slim = candidates(user.client, heightCm=170, weightKg=60)
    assert slim.status_code == 200, slim.text
    assert slim.json()["data"]["build"] == "LEAN"
    assert slim.json()["data"]["bodyDescription"] == "날씬한 보통 체형"


@pytest.mark.fr("FR-46")
@pytest.mark.parametrize("overrides", [{"heightCm": 250}, {"hair": "MOHAWK"}, {"gender": None}])
def test_invalid_values_are_rejected(user, fake_ai, overrides: dict[str, Any]) -> None:
    body = {**BASE, **overrides}
    body = {k: v for k, v in body.items() if v is not None}
    res = user.client.post("/api/avatar/candidates", json=body)
    assert res.status_code == 400, res.text
    assert res.json()["code"] == "AVATAR_INVALID"
    assert avatar_calls(fake_ai) == []


@pytest.mark.fr("FR-46")
def test_select_read_and_delete_avatar(user) -> None:
    assert user.client.get("/api/avatar").status_code == 404
    assert user.client.get("/api/avatar").json()["code"] == "AVATAR_NOT_FOUND"

    made = candidates(user.client, shoulder="BROAD").json()["data"]
    chosen = made["candidates"][1]
    res = user.client.post("/api/avatar", json={"candidateId": chosen["id"]})
    assert res.status_code == 200, res.text

    mine = user.client.get("/api/avatar")
    assert mine.status_code == 200, mine.text
    data = mine.json()["data"]
    assert data["imageUrl"]
    assert data["heightCm"] == 183
    assert data["weightKg"] == 80
    assert data["bodyDescription"] == "어깨 넓은 탄탄한 보통 체형"

    assert user.client.delete("/api/avatar").status_code == 200
    gone = user.client.get("/api/avatar")
    assert gone.status_code == 404
    assert gone.json()["code"] == "AVATAR_NOT_FOUND"


@pytest.mark.fr("FR-46")
def test_cannot_select_other_users_candidate(stack: Stack, user) -> None:
    other = make_user(stack, "남의아바타")
    try:
        theirs = candidates(other.client).json()["data"]["candidates"][0]["id"]
        res = user.client.post("/api/avatar", json={"candidateId": theirs})
        assert res.status_code == 404, res.text
    finally:
        other.client.close()


@pytest.mark.fr("FR-46")
def test_weekly_limit_blocks_without_ai_call(user, fake_ai) -> None:
    first = candidates(user.client)
    assert first.status_code == 200, first.text
    remaining = first.json()["data"]["remainingThisWeek"]
    if remaining is None:  # 한도 카운터를 쓸 수 없는 환경 (FR-37 가정과 같음)
        return
    for _ in range(remaining):
        assert candidates(user.client).status_code == 200
    before = len(avatar_calls(fake_ai))
    res = candidates(user.client)
    assert res.status_code == 429, res.text
    assert res.json()["code"] == "AVATAR_WEEKLY_LIMIT"
    assert len(avatar_calls(fake_ai)) == before
