"""FR-49 살까 말까 옷(후보 옷)을 내 옷장 코디에 섞어 입혀보기.

가정 (NOTES.md 참고)
- POST /api/vton 코디 모드에 extraGarment(파일)·extraCategory를 더한다. 후보 옷은 저장하지 않는다.
- 아바타 모드(useAvatar=true)로 확인한다(사진·동의·아바타 준비는 FR-46·47 테스트와 같다).
"""

from __future__ import annotations

from pathlib import Path
from typing import Any

import httpx
import pytest

OTHER_CANDIDATE = (Path(__file__).resolve().parents[1] / "fixtures" / "tiny_transparent.png").read_bytes()


def register(client: httpx.Client, image: bytes, filename: str) -> str:
    res = client.post("/api/clothes", files={"image": (filename, image, "image/jpeg")})
    assert res.status_code == 201, res.text
    return res.json()["data"]["id"]


def ready(client: httpx.Client) -> None:
    assert client.post("/api/users/me/consents/vton").status_code == 200
    res = client.post(
        "/api/avatar/candidates", json={"gender": "MALE", "ageGroup": "20S", "heightCm": 175, "weightKg": 70}
    )
    assert res.status_code == 200, res.text
    candidate = res.json()["data"]["candidates"][0]["id"]
    assert client.post("/api/avatar", json={"candidateId": candidate}).status_code == 200


def try_on(
    client: httpx.Client,
    board: bytes,
    ids: list[str],
    extra: bytes | None = None,
    category: str | None = None,
) -> httpx.Response:
    data: dict[str, Any] = {"useAvatar": "true"}
    if ids:
        data["clothesIds"] = ids
    if category is not None:
        data["extraCategory"] = category
    files: dict[str, Any] = {"garmentImage": ("outfit_board.png", board, "image/png")}
    if extra is not None:
        files["extraGarment"] = ("candidate.jpg", extra, "image/jpeg")
    return client.post("/api/vton", data=data, files=files)


def vton_calls(fake_ai: httpx.Client) -> int:
    res = fake_ai.get("/__calls")
    res.raise_for_status()
    return sum(1 for c in res.json() if c["path"] == "/ai/vton")


def top_and_bottom(client: httpx.Client, image: bytes) -> list[str]:
    return [
        register(client, image, "top_gray_sweatshirt.jpg"),
        register(client, image, "bottom_black_slacks.jpg"),
    ]


@pytest.mark.fr("FR-49")
def test_candidate_outer_with_my_top_and_bottom(user, fake_ai, tiny_jpg) -> None:
    ready(user.client)
    ids = top_and_bottom(user.client, tiny_jpg)
    res = try_on(user.client, tiny_jpg, ids, extra=tiny_jpg, category="OUTER")
    assert res.status_code == 200, res.text
    assert res.json()["data"]["resultImageUrl"]
    assert vton_calls(fake_ai) == 1

    closet = user.client.get("/api/clothes")
    assert closet.status_code == 200, closet.text
    assert len(closet.json()["data"]) == 2


@pytest.mark.fr("FR-49")
def test_candidate_alone_is_allowed(user, fake_ai, tiny_jpg) -> None:
    ready(user.client)
    res = try_on(user.client, tiny_jpg, [], extra=tiny_jpg, category="TOP")
    assert res.status_code == 200, res.text
    assert vton_calls(fake_ai) == 1


@pytest.mark.fr("FR-49")
@pytest.mark.parametrize(
    "with_extra, category",
    [(True, "TOP"), (True, None), (False, "OUTER")],
)
def test_invalid_candidate_requests(user, fake_ai, tiny_jpg, with_extra: bool, category: str | None) -> None:
    ready(user.client)
    ids = top_and_bottom(user.client, tiny_jpg)
    res = try_on(user.client, tiny_jpg, ids, extra=tiny_jpg if with_extra else None, category=category)
    assert res.status_code == 400, res.text
    assert res.json()["code"] == "VTON_OUTFIT_INVALID"
    assert vton_calls(fake_ai) == 0


@pytest.mark.fr("FR-49")
def test_reuse_depends_on_candidate_photo(user, fake_ai, tiny_jpg) -> None:
    ready(user.client)
    ids = top_and_bottom(user.client, tiny_jpg)
    first = try_on(user.client, tiny_jpg, ids, extra=tiny_jpg, category="OUTER")
    assert first.status_code == 200, first.text
    again = try_on(user.client, tiny_jpg, ids, extra=tiny_jpg, category="OUTER")
    assert again.status_code == 200, again.text
    assert again.json()["data"]["resultImageUrl"] == first.json()["data"]["resultImageUrl"]
    assert vton_calls(fake_ai) == 1

    other = try_on(user.client, tiny_jpg, ids, extra=OTHER_CANDIDATE, category="OUTER")
    assert other.status_code == 200, other.text
    assert vton_calls(fake_ai) == 2
