"""FR-42 옷 등록 보상: 첫 코디 목표·등록 직후 +N·다음에 등록하면 좋은 옷.

가정 (NOTES.md 참고)
- 살까 말까 문턱: 옷장(새 옷 제외)으로 코디를 1개 이상 만들 수 있어야 한다. 못 만들면 400, code = "CLOSET_TOO_SMALL".
  (FR-11의 '5벌 미만' 문턱을 이것으로 바꾼다.)
- POST /api/clothes 응답 data에 comboCountBefore, comboCountAfter (등록 전·후 옷장 전체 코디 수)가 더해진다.
  미분류(UNCLASSIFIED)·기타(ETC)처럼 코디에 안 쓰이는 옷은 두 값이 같다.
- GET /api/clothes/next-best → data: [{category, count, maxPlus}] 상의·하의·신발·아우터 4개.
  maxPlus = 그 종류의 가상 옷 1벌(색 등 속성 없음 = 모든 옷과 어울림)을 더했을 때 늘어나는 코디 수 (ComboEngine.addition).
  정렬: maxPlus 내림차순, 같으면 TOP, BOTTOM, SHOES, OUTER 순.
- 코디 수는 FR-09 가정과 같다 (기본색끼리는 모두 어울림).
"""

from __future__ import annotations

from typing import Any

import httpx
import pytest

NEW_TOP = "top_black_hoodie.jpg"


def register(client: httpx.Client, image: bytes, filename: str) -> dict[str, Any]:
    res = client.post("/api/clothes", files={"image": (filename, image, "image/jpeg")})
    assert res.status_code == 201, res.text
    return res.json()["data"]


def seed(client: httpx.Client, image: bytes, filenames: list[str]) -> None:
    for name in filenames:
        register(client, image, name)


def check(client: httpx.Client, image: bytes, filename: str) -> httpx.Response:
    return client.post("/api/purchase-checks", files={"image": (filename, image, "image/jpeg")})


@pytest.mark.fr("FR-42")
def test_closet_without_combo_is_too_small(user, tiny_jpg) -> None:
    seed(user.client, tiny_jpg, ["top_white_shirt.jpg", "bottom_black_slacks.jpg"])
    res = check(user.client, tiny_jpg, NEW_TOP)
    assert res.status_code == 400, res.text
    body = res.json()
    assert body["success"] is False
    assert body["code"] == "CLOSET_TOO_SMALL"


@pytest.mark.fr("FR-42")
def test_three_piece_closet_can_check(user, tiny_jpg) -> None:
    seed(user.client, tiny_jpg, ["top_white_shirt.jpg", "bottom_black_slacks.jpg", "shoes_white_sneakers.jpg"])
    res = check(user.client, tiny_jpg, NEW_TOP)
    assert res.status_code == 200, res.text
    data = res.json()["data"]
    assert data["comboCountBefore"] == 1
    assert data["plus"] == 1


@pytest.mark.fr("FR-42")
def test_register_returns_combo_counts_before_and_after(user, tiny_jpg) -> None:
    seed(user.client, tiny_jpg, ["top_white_shirt.jpg", "bottom_black_slacks.jpg"])
    shoes = register(user.client, tiny_jpg, "shoes_white_sneakers.jpg")
    assert shoes["comboCountBefore"] == 0
    assert shoes["comboCountAfter"] == 1

    second_bottom = register(user.client, tiny_jpg, "bottom_navy_pants.jpg")
    assert second_bottom["comboCountBefore"] == 1
    assert second_bottom["comboCountAfter"] == 2

    bag = register(user.client, tiny_jpg, "bag_brown_tote.jpg")
    assert bag["comboCountBefore"] == bag["comboCountAfter"] == 2


@pytest.mark.fr("FR-42")
def test_next_best_lists_max_plus_per_category(user, tiny_jpg) -> None:
    seed(user.client, tiny_jpg, [
        "top_white_shirt.jpg", "bottom_black_slacks.jpg", "bottom_navy_pants.jpg", "shoes_white_sneakers.jpg",
    ])
    res = user.client.get("/api/clothes/next-best")
    assert res.status_code == 200, res.text
    rows = res.json()["data"]
    got = [(r["category"], r["count"], r["maxPlus"]) for r in rows]
    # 상의·신발 1벌 더: 하의 2 × (나머지 1) = +2. 하의 1벌 더: +1. 아우터 1벌: 기존 코디 2개 각각에 걸쳐 +2.
    assert got == [("TOP", 1, 2), ("SHOES", 1, 2), ("OUTER", 0, 2), ("BOTTOM", 2, 1)]


@pytest.mark.fr("FR-42")
def test_next_best_on_empty_closet(user) -> None:
    res = user.client.get("/api/clothes/next-best")
    assert res.status_code == 200, res.text
    got = [(r["category"], r["count"], r["maxPlus"]) for r in res.json()["data"]]
    assert got == [("TOP", 0, 0), ("BOTTOM", 0, 0), ("SHOES", 0, 0), ("OUTER", 0, 0)]
