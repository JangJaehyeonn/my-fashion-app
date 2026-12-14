"""FR-47 아바타로 코디 입어보기.

가정 (NOTES.md 참고)
- POST /api/vton에 useAvatar=true면 personImage 없이 내 아바타 이미지로 코디 피팅을 한다(clothesIds 필수).
- 아바타 모드는 내 사진 피팅과 따로 센다: 응답 remainingThisWeek와 GET /api/vton/quota의 avatarRemainingThisWeek.
- 같은 아바타·같은 옷 묶음이면 재사용(외부 호출 없음, 횟수 안 씀).
- 주간 한도 카운터를 못 쓰는 환경(null)에서는 횟수 확인을 건너뛴다(FR-37 가정과 같음).
"""

from __future__ import annotations

from typing import Any

import httpx
import pytest


def register(client: httpx.Client, image: bytes, filename: str) -> str:
    res = client.post("/api/clothes", files={"image": (filename, image, "image/jpeg")})
    assert res.status_code == 201, res.text
    return res.json()["data"]["id"]


def consent(client: httpx.Client) -> None:
    assert client.post("/api/users/me/consents/vton").status_code == 200


def make_avatar(client: httpx.Client) -> None:
    res = client.post(
        "/api/avatar/candidates", json={"gender": "MALE", "ageGroup": "20S", "heightCm": 175, "weightKg": 70}
    )
    assert res.status_code == 200, res.text
    candidate = res.json()["data"]["candidates"][0]["id"]
    assert client.post("/api/avatar", json={"candidateId": candidate}).status_code == 200


def avatar_try_on(client: httpx.Client, image: bytes, ids: list[str]) -> httpx.Response:
    data: dict[str, Any] = {"useAvatar": "true"}
    if ids:
        data["clothesIds"] = ids
    return client.post(
        "/api/vton", data=data, files={"garmentImage": ("outfit_board.png", image, "image/png")}
    )


def quota(client: httpx.Client) -> dict[str, Any]:
    res = client.get("/api/vton/quota")
    assert res.status_code == 200, res.text
    return res.json()["data"]


def vton_calls(fake_ai: httpx.Client) -> int:
    res = fake_ai.get("/__calls")
    res.raise_for_status()
    return sum(1 for c in res.json() if c["path"] == "/ai/vton")


def three_clothes(client: httpx.Client, image: bytes) -> list[str]:
    return [
        register(client, image, "top_white_shirt.jpg"),
        register(client, image, "bottom_black_slacks.jpg"),
        register(client, image, "shoes_white_sneakers.jpg"),
    ]


@pytest.mark.fr("FR-47")
def test_avatar_try_on_without_person_photo(user, fake_ai, tiny_jpg) -> None:
    consent(user.client)
    make_avatar(user.client)
    ids = three_clothes(user.client, tiny_jpg)
    before = quota(user.client)
    assert "avatarRemainingThisWeek" in before

    res = avatar_try_on(user.client, tiny_jpg, ids)
    assert res.status_code == 200, res.text
    data = res.json()["data"]
    assert data["resultImageUrl"]
    assert vton_calls(fake_ai) == 1

    after = quota(user.client)
    if before["avatarRemainingThisWeek"] is not None:
        assert data["remainingThisWeek"] == before["avatarRemainingThisWeek"] - 1
        assert after["avatarRemainingThisWeek"] == before["avatarRemainingThisWeek"] - 1
    assert after["remainingThisWeek"] == before["remainingThisWeek"]


@pytest.mark.fr("FR-47")
def test_same_avatar_outfit_is_reused(user, fake_ai, tiny_jpg) -> None:
    consent(user.client)
    make_avatar(user.client)
    ids = three_clothes(user.client, tiny_jpg)
    first = avatar_try_on(user.client, tiny_jpg, ids)
    assert first.status_code == 200, first.text
    mid = quota(user.client)

    second = avatar_try_on(user.client, tiny_jpg, list(reversed(ids)))
    assert second.status_code == 200, second.text
    assert second.json()["data"]["resultImageUrl"] == first.json()["data"]["resultImageUrl"]
    assert vton_calls(fake_ai) == 1
    assert quota(user.client)["avatarRemainingThisWeek"] == mid["avatarRemainingThisWeek"]


@pytest.mark.fr("FR-47")
def test_avatar_try_on_without_avatar_is_404(user, tiny_jpg) -> None:
    consent(user.client)
    ids = three_clothes(user.client, tiny_jpg)
    res = avatar_try_on(user.client, tiny_jpg, ids)
    assert res.status_code == 404, res.text
    assert res.json()["code"] == "AVATAR_NOT_FOUND"


@pytest.mark.fr("FR-47")
def test_avatar_try_on_requires_clothes_ids(user, tiny_jpg) -> None:
    consent(user.client)
    make_avatar(user.client)
    res = avatar_try_on(user.client, tiny_jpg, [])
    assert res.status_code == 400, res.text
    assert res.json()["code"] == "VTON_OUTFIT_INVALID"
