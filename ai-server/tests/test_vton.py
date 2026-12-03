"""FR-18: POST /ai/vton calls the HF Space with is_checked_crop=True. The gradio Client is mocked (no real Space call)."""

from __future__ import annotations

import base64
from pathlib import Path
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.routers import vton as vton_router
from app.services import vton_service


class FakeClient:
    def __init__(self, result_path: Path) -> None:
        self.result_path = result_path
        self.calls: list[dict[str, Any]] = []

    def predict(self, **kwargs: Any) -> tuple[str, str]:
        self.calls.append(kwargs)
        return (str(self.result_path), str(self.result_path))


@pytest.fixture
def fake_client(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> FakeClient:
    result_path = tmp_path / "result.png"
    result_path.write_bytes(b"tryon-result")
    client = FakeClient(result_path)
    monkeypatch.setattr(vton_service, "_get_client", lambda: client)
    monkeypatch.setattr(vton_service, "handle_file", lambda path: {"path": path})
    return client


@pytest.fixture
def api() -> TestClient:
    app = FastAPI()
    app.include_router(vton_router.router)
    return TestClient(app)


def post_tryon(api: TestClient) -> Any:
    return api.post(
        "/ai/vton",
        files={
            "person_image": ("person.jpg", b"person-jpeg", "image/jpeg"),
            "garment_image": ("garment.jpg", b"garment-jpeg", "image/jpeg"),
        },
        data={"garment_desc": "블랙 니트"},
    )


def test_tryon_calls_space_with_auto_crop(api: TestClient, fake_client: FakeClient) -> None:
    response = post_tryon(api)

    assert response.status_code == 200
    assert len(fake_client.calls) == 1
    call = fake_client.calls[0]
    assert call["is_checked_crop"] is True
    assert call["api_name"] == "/tryon"
    assert call["garment_des"] == "블랙 니트"


def test_tryon_returns_result_image_as_base64(api: TestClient, fake_client: FakeClient) -> None:
    response = post_tryon(api)

    assert response.json()["resultImageBase64"] == base64.b64encode(b"tryon-result").decode("utf-8")
