"""FR-43 코디 공유 카드(이번 주 코디)용 주간 착용 기록 API.

가정 (NOTES.md 참고)
- GET /api/wears/week?date=YYYY-MM-DD → 그 날짜가 든 주(월요일~일요일, 한국 날짜)의 착용 기록.
  data: {start(월요일), end(일요일), recordedDays(기록이 1벌이라도 있는 날 수), distinctClothesCount(그 주에 입은 서로 다른 옷 수),
         days: [{date, clothes: [{id, name, category, imageUrl}]}] 7개(월→일, 기록 없는 날은 빈 목록)}
- 같은 날 같은 옷을 두 번 기록해도 그날 목록에는 한 번만 나온다. 다른 사용자의 기록은 보이지 않는다.
- date를 빼면 400.
"""

from __future__ import annotations

from datetime import date, timedelta
from typing import Any

import httpx
import pytest

from acceptance.conftest import Stack, make_user


def register(client: httpx.Client, image: bytes, filename: str) -> dict[str, Any]:
    res = client.post("/api/clothes", files={"image": (filename, image, "image/jpeg")})
    assert res.status_code == 201, res.text
    return res.json()["data"]


def wear_ok(client: httpx.Client, ids: list[str], day: date | None = None) -> None:
    body: dict[str, Any] = {"clothesIds": ids}
    if day is not None:
        body["date"] = day.isoformat()
    res = client.post("/api/wears", json=body)
    assert res.status_code in (200, 201), res.text


def server_today(stack: Stack, image: bytes) -> date:
    scratch = make_user(stack, "오늘확인")
    try:
        clothes_id = register(scratch.client, image, "bag_brown_tote.jpg")["id"]
        wear_ok(scratch.client, [clothes_id])
        listed = {c["id"]: c for c in scratch.client.get("/api/clothes").json()["data"]}
        return date.fromisoformat(str(listed[clothes_id]["lastWornAt"])[:10])
    finally:
        scratch.client.close()


def last_week_monday(today: date) -> date:
    return today - timedelta(days=today.weekday() + 7)


@pytest.mark.fr("FR-43")
def test_week_groups_wears_by_day(stack, user, tiny_jpg) -> None:
    ids = {alias: register(user.client, tiny_jpg, name)["id"] for alias, name in {
        "t1": "top_white_shirt.jpg", "t2": "top_grey_tee.jpg",
        "b1": "bottom_black_slacks.jpg", "s1": "shoes_white_sneakers.jpg",
    }.items()}
    monday = last_week_monday(server_today(stack, tiny_jpg))
    wear_ok(user.client, [ids["t1"], ids["b1"], ids["s1"]], monday)
    wear_ok(user.client, [ids["t1"]], monday)  # 같은 날 같은 옷을 다시 기록
    wear_ok(user.client, [ids["t2"], ids["b1"], ids["s1"]], monday + timedelta(days=2))
    wear_ok(user.client, [ids["t2"]], monday + timedelta(days=7))  # 다음 주: 빠진다

    res = user.client.get("/api/wears/week", params={"date": (monday + timedelta(days=3)).isoformat()})
    assert res.status_code == 200, res.text
    data = res.json()["data"]
    assert data["start"] == monday.isoformat()
    assert data["end"] == (monday + timedelta(days=6)).isoformat()
    assert data["recordedDays"] == 2
    assert data["distinctClothesCount"] == 4

    days = data["days"]
    assert [d["date"] for d in days] == [(monday + timedelta(days=i)).isoformat() for i in range(7)]
    assert sorted(c["id"] for c in days[0]["clothes"]) == sorted([ids["t1"], ids["b1"], ids["s1"]])
    assert days[1]["clothes"] == []
    assert sorted(c["id"] for c in days[2]["clothes"]) == sorted([ids["t2"], ids["b1"], ids["s1"]])
    first = days[0]["clothes"][0]
    assert {"id", "name", "category", "imageUrl"} <= set(first)


@pytest.mark.fr("FR-43")
def test_week_hides_other_users(stack, user, tiny_jpg) -> None:
    other = make_user(stack, "다른사람")
    try:
        cid = register(other.client, tiny_jpg, "top_white_shirt.jpg")["id"]
        monday = last_week_monday(server_today(stack, tiny_jpg))
        wear_ok(other.client, [cid], monday)
        res = user.client.get("/api/wears/week", params={"date": monday.isoformat()})
        assert res.status_code == 200, res.text
        data = res.json()["data"]
        assert data["recordedDays"] == 0
        assert data["distinctClothesCount"] == 0
        assert all(d["clothes"] == [] for d in data["days"])
    finally:
        other.client.close()


@pytest.mark.fr("FR-43")
def test_week_requires_date(user) -> None:
    res = user.client.get("/api/wears/week")
    assert res.status_code == 400, res.text
