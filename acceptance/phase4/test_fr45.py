"""FR-45 코디 통째로 입어보기 (여러 벌 가상 피팅).

가정 (NOTES.md 참고)
- 기존 POST /api/vton에 선택 필드 clothesIds(여러 번 보내는 폼 필드, 1~4개)를 더한다. clothesIds가 있으면 '코디 모드'.
  garmentImage에는 앱이 만든 코디 그림(플랫레이) 한 장이 온다.
- 코디 모드 검사: 모두 내 옷이어야 한다(아니면 404). 종류는 아우터·상의·하의·신발 중 서로 달라야 하고 4개 이하(아니면 400,
  code = "VTON_OUTFIT_INVALID").
- 성공한 생성 1번이 주간 한도 1회다 (FR-37과 같음). 응답 data.remainingThisWeek가 1 줄어든다.
- 가짜 AI 서버의 /ai/vton은 폼 내용과 관계없이 작은 PNG를 돌려준다 (바꾸지 않는다).
"""

from __future__ import annotations

from typing import Any

import httpx
import pytest

from acceptance.conftest import Stack, make_user


def register(client: httpx.Client, image: bytes, filename: str) -> str:
    res = client.post("/api/clothes", files={"image": (filename, image, "image/jpeg")})
    assert res.status_code == 201, res.text
    return res.json()["data"]["id"]


def consent(client: httpx.Client) -> None:
    assert client.post("/api/users/me/consents/vton").status_code == 200


def outfit_try_on(client: httpx.Client, image: bytes, ids: list[str]) -> httpx.Response:
    return client.post(
        "/api/vton",
        data={"clothesIds": ids},
        files={
            "personImage": ("person.jpg", image, "image/jpeg"),
            "garmentImage": ("outfit_board.png", image, "image/png"),
        },
    )


def remaining(client: httpx.Client) -> Any:
    res = client.get("/api/vton/quota")
    assert res.status_code == 200, res.text
    return res.json()["data"]["remainingThisWeek"]


@pytest.mark.fr("FR-45")
def test_outfit_try_on_uses_one_weekly_count(user, tiny_jpg) -> None:
    consent(user.client)
    ids = [
        register(user.client, tiny_jpg, "top_white_shirt.jpg"),
        register(user.client, tiny_jpg, "bottom_black_slacks.jpg"),
        register(user.client, tiny_jpg, "shoes_white_sneakers.jpg"),
    ]
    before = remaining(user.client)
    res = outfit_try_on(user.client, tiny_jpg, ids)
    assert res.status_code == 200, res.text
    data = res.json()["data"]
    assert data["resultImageUrl"]
    if before is not None:
        assert data["remainingThisWeek"] == before - 1


@pytest.mark.fr("FR-45")
def test_outfit_with_other_users_clothes_is_404(stack: Stack, user, tiny_jpg) -> None:
    consent(user.client)
    other = make_user(stack, "남의코디")
    try:
        theirs = register(other.client, tiny_jpg, "top_white_shirt.jpg")
        mine = register(user.client, tiny_jpg, "bottom_black_slacks.jpg")
        res = outfit_try_on(user.client, tiny_jpg, [theirs, mine])
        assert res.status_code == 404, res.text
    finally:
        other.client.close()


@pytest.mark.fr("FR-45")
def test_outfit_with_two_tops_is_invalid(user, tiny_jpg) -> None:
    consent(user.client)
    ids = [
        register(user.client, tiny_jpg, "top_white_shirt.jpg"),
        register(user.client, tiny_jpg, "top_grey_tee.jpg"),
        register(user.client, tiny_jpg, "bottom_black_slacks.jpg"),
    ]
    res = outfit_try_on(user.client, tiny_jpg, ids)
    assert res.status_code == 400, res.text
    assert res.json()["code"] == "VTON_OUTFIT_INVALID"


@pytest.mark.fr("FR-45")
def test_outfit_with_bag_is_invalid(user, tiny_jpg) -> None:
    consent(user.client)
    ids = [
        register(user.client, tiny_jpg, "top_white_shirt.jpg"),
        register(user.client, tiny_jpg, "bag_brown_tote.jpg"),
    ]
    res = outfit_try_on(user.client, tiny_jpg, ids)
    assert res.status_code == 400, res.text
    assert res.json()["code"] == "VTON_OUTFIT_INVALID"
