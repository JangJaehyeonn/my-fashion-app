"""FR-36 (1): VTON_ENGINE picks HF Space IDM-VTON (default) or Gemini. The gradio Client and the Gemini SDK client are mocked."""

from __future__ import annotations

import base64
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from google.genai import types
from pydantic import ValidationError

from app.core import config
from app.routers import vton as vton_router
from app.services import vton_gemini, vton_service

ENV_NAMES = ("VTON_ENGINE", "VTON_GEMINI_MODEL", "VTON_PHOTO_MODEL", "GEMINI_API_KEY")


class FakeSpace:
    def __init__(self, result_path: Path) -> None:
        self.result_path = result_path
        self.calls: list[dict[str, Any]] = []

    def predict(self, **kwargs: Any) -> tuple[str, str]:
        self.calls.append(kwargs)
        return (str(self.result_path), str(self.result_path))


class FailingSpace:
    def predict(self, **kwargs: Any) -> tuple[str, str]:
        raise RuntimeError("queue full")


class FakeGemini:
    """Stands in for genai.Client: records generate_content calls and answers with a fixed response or error."""

    def __init__(self, answer: types.GenerateContentResponse | Exception) -> None:
        self.answer = answer
        self.calls: list[dict[str, Any]] = []
        self.aio = SimpleNamespace(models=SimpleNamespace(generate_content=self.generate_content))

    async def generate_content(self, **kwargs: Any) -> types.GenerateContentResponse:
        self.calls.append(kwargs)
        if isinstance(self.answer, Exception):
            raise self.answer
        return self.answer


def image_response(data: bytes) -> types.GenerateContentResponse:
    return types.GenerateContentResponse(candidates=[types.Candidate(
        content=types.Content(role="model", parts=[
            types.Part(text="여기 있습니다"),
            types.Part(inline_data=types.Blob(data=data, mime_type="image/png")),
        ]),
        finish_reason=types.FinishReason.STOP,
    )])


def text_only_response() -> types.GenerateContentResponse:
    return types.GenerateContentResponse(candidates=[types.Candidate(
        content=types.Content(role="model", parts=[types.Part(text="이미지를 만들 수 없습니다")]),
        finish_reason=types.FinishReason.STOP,
    )])


def image_safety_response() -> types.GenerateContentResponse:
    return types.GenerateContentResponse(candidates=[types.Candidate(finish_reason=types.FinishReason.IMAGE_SAFETY)])


def prompt_blocked_response() -> types.GenerateContentResponse:
    return types.GenerateContentResponse(
        prompt_feedback=types.GenerateContentResponsePromptFeedback(block_reason=types.BlockedReason.SAFETY))


def settings_from_env(monkeypatch: pytest.MonkeyPatch, env: dict[str, str]) -> config.Settings:
    for name in ENV_NAMES:
        monkeypatch.delenv(name, raising=False)
    for name, value in env.items():
        monkeypatch.setenv(name, value)
    return config.Settings(_env_file=None)


def use_engine(monkeypatch: pytest.MonkeyPatch, engine: str, model: str = "gemini-2.5-flash-image") -> None:
    monkeypatch.setattr(config.settings, "vton_engine", engine)
    monkeypatch.setattr(config.settings, "vton_gemini_model", model)


@pytest.fixture
def space(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> FakeSpace:
    result_path = tmp_path / "result.png"
    result_path.write_bytes(b"idm-result")
    fake = FakeSpace(result_path)
    monkeypatch.setattr(vton_service, "_get_client", lambda: fake)
    monkeypatch.setattr(vton_service, "handle_file", lambda path: {"path": path})
    return fake


def fake_gemini(monkeypatch: pytest.MonkeyPatch, answer: types.GenerateContentResponse | Exception) -> FakeGemini:
    fake = FakeGemini(answer)
    monkeypatch.setattr(vton_gemini, "_get_client", lambda: fake)
    return fake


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
            "garment_image": ("garment.png", b"garment-png", "image/png"),
        },
        data={"garment_desc": "블랙 니트"},
    )


# ---- settings ----

def test_engine_defaults_to_idm_and_gemini_model_default(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {})
    assert loaded.vton_engine == "idm"
    assert loaded.vton_gemini_model == "gemini-2.5-flash-image"
    assert loaded.gemini_api_key is None


def test_blank_engine_and_model_fall_back_to_defaults(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {"VTON_ENGINE": " ", "VTON_GEMINI_MODEL": ""})
    assert (loaded.vton_engine, loaded.vton_gemini_model) == ("idm", "gemini-2.5-flash-image")


def test_gemini_engine_reads_model_and_key(monkeypatch: pytest.MonkeyPatch) -> None:
    loaded = settings_from_env(monkeypatch, {"VTON_ENGINE": "Gemini", "VTON_GEMINI_MODEL": "gemini-3-pro-image",
                                             "GEMINI_API_KEY": "test-not-a-real-key"})
    assert (loaded.vton_engine, loaded.vton_gemini_model) == ("gemini", "gemini-3-pro-image")


@pytest.mark.parametrize("key", [None, "", "  "])
def test_gemini_engine_without_key_stops_with_variable_name(monkeypatch: pytest.MonkeyPatch, key: str | None) -> None:
    env = {"VTON_ENGINE": "gemini"} if key is None else {"VTON_ENGINE": "gemini", "GEMINI_API_KEY": key}
    with pytest.raises(ValidationError, match="GEMINI_API_KEY"):
        settings_from_env(monkeypatch, env)


def test_unknown_engine_stops_with_variable_name(monkeypatch: pytest.MonkeyPatch) -> None:
    with pytest.raises(ValidationError, match="VTON_ENGINE"):
        settings_from_env(monkeypatch, {"VTON_ENGINE": "kolors"})


def test_idm_engine_does_not_need_gemini_key(monkeypatch: pytest.MonkeyPatch) -> None:
    assert settings_from_env(monkeypatch, {"VTON_ENGINE": "idm"}).vton_engine == "idm"


# ---- engine dispatch ----

def test_default_engine_calls_hf_space_not_gemini(api: TestClient, space: FakeSpace,
                                                  monkeypatch: pytest.MonkeyPatch) -> None:
    use_engine(monkeypatch, "idm")
    gemini = fake_gemini(monkeypatch, image_response(b"never"))

    response = post_tryon(api)

    assert response.status_code == 200
    assert response.json()["resultImageBase64"] == base64.b64encode(b"idm-result").decode("utf-8")
    assert len(space.calls) == 1 and space.calls[0]["api_name"] == "/tryon"
    assert gemini.calls == []


def test_gemini_engine_sends_both_images_with_the_configured_model(api: TestClient, space: FakeSpace,
                                                                   monkeypatch: pytest.MonkeyPatch) -> None:
    use_engine(monkeypatch, "gemini", "gemini-3.1-flash-image-preview")
    gemini = fake_gemini(monkeypatch, image_response(b"gemini-result"))

    response = post_tryon(api)

    assert response.status_code == 200
    assert response.json()["resultImageBase64"] == base64.b64encode(b"gemini-result").decode("utf-8")
    assert space.calls == []
    assert len(gemini.calls) == 1
    call = gemini.calls[0]
    assert call["model"] == "gemini-3.1-flash-image-preview"
    prompt, person, garment = call["contents"]
    assert prompt == vton_gemini.TRYON_PROMPT
    assert (person.inline_data.data, person.inline_data.mime_type) == (b"person-jpeg", "image/jpeg")
    assert (garment.inline_data.data, garment.inline_data.mime_type) == (b"garment-png", "image/png")
    assert call["config"].response_modalities == ["IMAGE"]
    assert call["config"].image_config.image_size == "512"


def test_prompt_keeps_person_and_garment_details() -> None:
    for words in ("face", "body shape", "pose", "background", "color", "pattern", "logos"):
        assert words in vton_gemini.TRYON_PROMPT


def test_prompt_excludes_app_screen_elements_from_garment_screenshots() -> None:
    """FR-37: shopping app screenshots must not leak hearts, numbers or buttons into the result."""
    prompt = vton_gemini.TRYON_PROMPT
    assert "use only the garment itself" in prompt
    assert "Do not put any app screen elements" in prompt
    for element in ("text", "prices", "icons", "buttons", "screen borders"):
        assert element in prompt


def test_prompt_keeps_framing_and_aspect_ratio_of_the_person_photo() -> None:
    """FR-37: one photo with the same framing and aspect ratio as the first image."""
    assert "a single photo with the same framing and aspect ratio as the first image" in vton_gemini.TRYON_PROMPT


@pytest.mark.parametrize(("model", "size"), [
    ("gemini-2.5-flash-image", None),
    ("gemini-3.1-flash-image", "512"),
    ("gemini-3.1-flash-image-preview", "512"),
    ("gemini-3-pro-image", "1K"),
    ("gemini-3-pro-image-preview", "1K"),
])
def test_smallest_resolution_per_model(model: str, size: str | None) -> None:
    config_ = vton_gemini.build_config(model)
    assert (config_.image_config.image_size if config_.image_config else None) == size


# ---- failures look like HF Space failures ----

def hf_failure(api: TestClient, monkeypatch: pytest.MonkeyPatch) -> Any:
    use_engine(monkeypatch, "idm")
    monkeypatch.setattr(vton_service, "_get_client", lambda: FailingSpace())
    monkeypatch.setattr(vton_service, "handle_file", lambda path: {"path": path})
    return post_tryon(api)


@pytest.mark.parametrize("answer", [
    RuntimeError("503 UNAVAILABLE"),
    text_only_response(),
    image_safety_response(),
    prompt_blocked_response(),
    types.GenerateContentResponse(candidates=[]),
], ids=["call-error", "no-image", "image-safety", "prompt-blocked", "no-candidates"])
def test_gemini_failure_returns_the_same_error_as_hf_space(api: TestClient, monkeypatch: pytest.MonkeyPatch,
                                                           answer: Any) -> None:
    expected = hf_failure(api, monkeypatch)
    use_engine(monkeypatch, "gemini")
    fake_gemini(monkeypatch, answer)

    response = post_tryon(api)

    assert expected.status_code == 503
    assert response.status_code == expected.status_code
    assert set(response.json()) == set(expected.json())
    assert response.json()["detail"].startswith("가상 피팅 생성에 실패했습니다")


def test_gemini_client_is_created_lazily_with_the_key(monkeypatch: pytest.MonkeyPatch) -> None:
    created: list[str | None] = []

    class Client:
        def __init__(self, api_key: str | None) -> None:
            created.append(api_key)

    monkeypatch.setattr(vton_gemini, "_client", None)
    monkeypatch.setattr(vton_gemini.genai, "Client", Client)
    monkeypatch.setattr(config.settings, "gemini_api_key", "test-not-a-real-key")
    first = vton_gemini._get_client()
    assert vton_gemini._get_client() is first
    assert created == ["test-not-a-real-key"]


# ---- FR-45: outfit mode ----

def post_outfit(api: TestClient, mode: str | None) -> Any:
    data = {"garment_desc": "outer: 검정 코트; top: 흰색 셔츠; bottom: 검정 슬랙스"}
    if mode is not None:
        data["mode"] = mode
    return api.post(
        "/ai/vton",
        files={
            "person_image": ("person.jpg", b"person-jpeg", "image/jpeg"),
            "garment_image": ("outfit_board.png", b"board-png", "image/png"),
        },
        data=data,
    )


def test_outfit_mode_uses_the_outfit_board_prompt(api: TestClient, space: FakeSpace,
                                                  monkeypatch: pytest.MonkeyPatch) -> None:
    use_engine(monkeypatch, "gemini")
    gemini = fake_gemini(monkeypatch, image_response(b"outfit-result"))

    response = post_outfit(api, "outfit")

    assert response.status_code == 200
    assert response.json()["resultImageBase64"] == base64.b64encode(b"outfit-result").decode("utf-8")
    prompt, person, board = gemini.calls[0]["contents"]
    assert prompt.startswith(vton_gemini.OUTFIT_TRYON_PROMPT)
    assert prompt != vton_gemini.TRYON_PROMPT
    assert "검정 코트" in prompt and "흰색 셔츠" in prompt and "검정 슬랙스" in prompt
    assert (person.inline_data.data, board.inline_data.data) == (b"person-jpeg", b"board-png")


@pytest.mark.parametrize("mode", [None, "single"])
def test_single_mode_and_default_keep_the_original_prompt(api: TestClient, space: FakeSpace,
                                                          monkeypatch: pytest.MonkeyPatch, mode: str | None) -> None:
    use_engine(monkeypatch, "gemini")
    gemini = fake_gemini(monkeypatch, image_response(b"single-result"))

    response = post_outfit(api, mode)

    assert response.status_code == 200
    assert gemini.calls[0]["contents"][0] == vton_gemini.TRYON_PROMPT


def test_unknown_mode_is_rejected_without_a_call(api: TestClient, space: FakeSpace,
                                                monkeypatch: pytest.MonkeyPatch) -> None:
    use_engine(monkeypatch, "gemini")
    gemini = fake_gemini(monkeypatch, image_response(b"never"))

    response = post_outfit(api, "layered")

    assert response.status_code == 400
    assert gemini.calls == []


def test_outfit_prompt_wears_every_garment_and_keeps_the_person() -> None:
    prompt = vton_gemini.OUTFIT_TRYON_PROMPT
    assert "outfit board" in prompt
    assert "wearing every garment" in prompt
    assert "Do not leave out any garment" in prompt
    for words in ("face", "body shape", "pose", "background"):
        assert words in prompt


def test_outfit_prompt_without_desc_is_the_plain_board_prompt() -> None:
    assert vton_gemini.build_prompt("outfit", "  ") == vton_gemini.OUTFIT_TRYON_PROMPT
    assert vton_gemini.build_prompt("single", "흰색 셔츠") == vton_gemini.TRYON_PROMPT


def test_idm_engine_ignores_outfit_mode(api: TestClient, space: FakeSpace, monkeypatch: pytest.MonkeyPatch) -> None:
    use_engine(monkeypatch, "idm")

    response = post_outfit(api, "outfit")

    assert response.status_code == 200
    assert len(space.calls) == 1


# ---- FR-47: personKind (photo|avatar) picks the prompt and model ----

def use_models(monkeypatch: pytest.MonkeyPatch, gemini_model: str, photo_model: str) -> None:
    use_engine(monkeypatch, "gemini", gemini_model)
    monkeypatch.setattr(config.settings, "vton_photo_model", photo_model)


def post_kind(api: TestClient, mode: str | None, person_kind: str | None) -> Any:
    data = {"garment_desc": "outer: 검정 코트; top: 흰색 셔츠; bottom: 검정 슬랙스"}
    if mode is not None:
        data["mode"] = mode
    if person_kind is not None:
        data["personKind"] = person_kind
    return api.post(
        "/ai/vton",
        files={
            "person_image": ("person.png", b"person-png", "image/png"),
            "garment_image": ("outfit_board.png", b"board-png", "image/png"),
        },
        data=data,
    )


def test_photo_model_defaults_to_3_pro_and_blank_falls_back(monkeypatch: pytest.MonkeyPatch) -> None:
    assert settings_from_env(monkeypatch, {}).vton_photo_model == "gemini-3-pro-image"
    assert settings_from_env(monkeypatch, {"VTON_PHOTO_MODEL": " "}).vton_photo_model == "gemini-3-pro-image"
    loaded = settings_from_env(monkeypatch, {"VTON_PHOTO_MODEL": "gemini-3.1-flash-image"})
    assert loaded.vton_photo_model == "gemini-3.1-flash-image"


def test_avatar_uses_the_studio_prompt_and_vton_gemini_model(api: TestClient, space: FakeSpace,
                                                              monkeypatch: pytest.MonkeyPatch) -> None:
    use_models(monkeypatch, "gemini-2.5-flash-image", "gemini-3-pro-image")
    gemini = fake_gemini(monkeypatch, image_response(b"avatar-result"))

    response = post_kind(api, "outfit", "avatar")

    assert response.status_code == 200
    call = gemini.calls[0]
    assert call["model"] == "gemini-2.5-flash-image"
    prompt, person, board = call["contents"]
    assert prompt.startswith(vton_gemini.AVATAR_OUTFIT_TRYON_PROMPT)
    assert "검정 코트" in prompt
    assert (person.inline_data.data, board.inline_data.data) == (b"person-png", b"board-png")


def test_photo_outfit_uses_the_mirror_prompt_and_vton_photo_model(api: TestClient, space: FakeSpace,
                                                                   monkeypatch: pytest.MonkeyPatch) -> None:
    use_models(monkeypatch, "gemini-2.5-flash-image", "gemini-3-pro-image")
    gemini = fake_gemini(monkeypatch, image_response(b"photo-result"))

    response = post_kind(api, "outfit", "photo")

    assert response.status_code == 200
    call = gemini.calls[0]
    assert call["model"] == "gemini-3-pro-image"
    assert call["config"].image_config.image_size == "1K"
    assert call["contents"][0].startswith(vton_gemini.OUTFIT_TRYON_PROMPT)


def test_person_kind_defaults_to_photo(api: TestClient, space: FakeSpace, monkeypatch: pytest.MonkeyPatch) -> None:
    use_models(monkeypatch, "gemini-2.5-flash-image", "gemini-3-pro-image")
    gemini = fake_gemini(monkeypatch, image_response(b"photo-result"))

    assert post_kind(api, "outfit", None).status_code == 200
    assert gemini.calls[0]["model"] == "gemini-3-pro-image"
    assert gemini.calls[0]["contents"][0].startswith(vton_gemini.OUTFIT_TRYON_PROMPT)


@pytest.mark.parametrize("person_kind", [None, "photo"])
def test_single_mode_keeps_the_original_prompt_and_model(api: TestClient, space: FakeSpace,
                                                         monkeypatch: pytest.MonkeyPatch,
                                                         person_kind: str | None) -> None:
    use_models(monkeypatch, "gemini-2.5-flash-image", "gemini-3-pro-image")
    gemini = fake_gemini(monkeypatch, image_response(b"single-result"))

    assert post_kind(api, "single", person_kind).status_code == 200
    assert gemini.calls[0]["model"] == "gemini-2.5-flash-image"
    assert gemini.calls[0]["contents"][0] == vton_gemini.TRYON_PROMPT


def test_unknown_person_kind_is_rejected_without_a_call(api: TestClient, space: FakeSpace,
                                                       monkeypatch: pytest.MonkeyPatch) -> None:
    use_engine(monkeypatch, "gemini")
    gemini = fake_gemini(monkeypatch, image_response(b"never"))

    assert post_kind(api, "outfit", "mannequin").status_code == 400
    assert gemini.calls == []


def test_studio_prompt_replaces_the_base_clothes_and_keeps_the_person() -> None:
    prompt = vton_gemini.AVATAR_OUTFIT_TRYON_PROMPT
    for words in ("same person", "face", "body shape", "pose", "grey background",
                  "light grey t-shirt", "shorts", "socks", "Do not leave out any garment"):
        assert words in prompt
    assert "Put the outer layer on top of the top, worn open at the front" in prompt
    assert "If the outfit board has no shoes, keep the white socks" in prompt


def test_mirror_prompt_keeps_one_person_the_phone_hand_and_the_whole_outfit() -> None:
    prompt = vton_gemini.OUTFIT_TRYON_PROMPT
    assert "mirror selfie" in prompt
    assert "Draw only the one person seen in the mirror and do not add any new person" in prompt
    assert "hand holding the phone" in prompt and "face" in prompt and "hair" in prompt
    assert "without cropping or changing them" in prompt
    assert "Change the clothes on the whole body, not only part of it" in prompt
    assert "Put the outer layer on top of the top" in prompt
    assert "composition" in prompt and "background" in prompt
