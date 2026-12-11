"""FR-44 옷 사진 다듬기: 이미 등록한 옷의 사진만 바꾸는 API.

가정 (NOTES.md 참고)
- PUT /api/clothes/{id}/image, multipart 필드 image (PNG 또는 JPEG). 200, data는 옷 응답(ClothesResponse).
- 사진(imageUrl)만 바뀌고 name·category·color·wearCount는 그대로다. 다시 분류하지 않는다.
- 다른 사용자의 옷이면 404, 이미지가 아닌 파일이면 400.
- 다듬은 사진은 투명 배경 PNG로 올라온다 (fixtures/tiny_transparent.png, 4x4 완전 투명).
"""

from __future__ import annotations

from pathlib import Path
from typing import Any

import httpx
import pytest

from acceptance.conftest import Stack, make_user

FIXTURES = Path(__file__).resolve().parent.parent / "fixtures"


def register(client: httpx.Client, image: bytes, filename: str) -> dict[str, Any]:
    res = client.post("/api/clothes", files={"image": (filename, image, "image/jpeg")})
    assert res.status_code == 201, res.text
    return res.json()["data"]


def listed(client: httpx.Client, clothes_id: str) -> dict[str, Any]:
    rows = client.get("/api/clothes").json()["data"]
    return next(r for r in rows if r["id"] == clothes_id)


def transparent_png() -> bytes:
    return (FIXTURES / "tiny_transparent.png").read_bytes()


@pytest.mark.fr("FR-44")
def test_replace_image_keeps_everything_else(user, tiny_jpg) -> None:
    created = register(user.client, tiny_jpg, "top_white_shirt.jpg")
    res = user.client.post("/api/wears", json={"clothesIds": [created["id"]]})
    assert res.status_code in (200, 201), res.text
    before = listed(user.client, created["id"])

    res = user.client.put(
        f"/api/clothes/{created['id']}/image",
        files={"image": ("cleaned.png", transparent_png(), "image/png")},
    )
    assert res.status_code == 200, res.text
    after = listed(user.client, created["id"])

    assert after["imageUrl"] != before["imageUrl"]
    for key in ("name", "category", "color", "wearCount"):
        assert after[key] == before[key], key


@pytest.mark.fr("FR-44")
def test_replace_image_of_other_user_is_404(stack: Stack, user, tiny_jpg) -> None:
    other = make_user(stack, "남의옷")
    try:
        theirs = register(other.client, tiny_jpg, "top_white_shirt.jpg")
        res = user.client.put(
            f"/api/clothes/{theirs['id']}/image",
            files={"image": ("cleaned.png", transparent_png(), "image/png")},
        )
        assert res.status_code == 404, res.text
    finally:
        other.client.close()


@pytest.mark.fr("FR-44")
def test_replace_image_rejects_non_image(user, tiny_jpg) -> None:
    created = register(user.client, tiny_jpg, "top_white_shirt.jpg")
    res = user.client.put(
        f"/api/clothes/{created['id']}/image",
        files={"image": ("notes.txt", b"not an image", "text/plain")},
    )
    assert res.status_code == 400, res.text
