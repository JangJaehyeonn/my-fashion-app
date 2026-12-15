"""FR-50: wearing options → fixed instructions. The Gemini client is mocked; no real call."""

from __future__ import annotations

import re
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from google.genai import types

from app.core import config
from app.routers import vton as vton_router
from app.services import vton_gemini, vton_style


class FakeGemini:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        self.aio = SimpleNamespace(models=SimpleNamespace(generate_content=self.generate_content))

    async def generate_content(self, **kwargs: Any) -> types.GenerateContentResponse:
        self.calls.append(kwargs)
        return types.GenerateContentResponse(candidates=[types.Candidate(
            content=types.Content(role="model", parts=[
                types.Part(inline_data=types.Blob(data=b"styled", mime_type="image/png")),
            ]),
            finish_reason=types.FinishReason.STOP,
        )])


@pytest.fixture
def gemini(monkeypatch: pytest.MonkeyPatch) -> FakeGemini:
    monkeypatch.setattr(config.settings, "vton_engine", "gemini")
    monkeypatch.setattr(config.settings, "vton_gemini_model", "gemini-2.5-flash-image")
    fake = FakeGemini()
    monkeypatch.setattr(vton_gemini, "_get_client", lambda: fake)
    return fake


@pytest.fixture
def api() -> TestClient:
    app = FastAPI()
    app.include_router(vton_router.router)
    return TestClient(app)


def post(api: TestClient, mode: str, style: str | None, person_kind: str = "avatar") -> Any:
    data = {"garment_desc": "top: 흰색 셔츠; bottom: 검정 슬랙스", "mode": mode, "personKind": person_kind}
    if style is not None:
        data["styleOptions"] = style
    return api.post(
        "/ai/vton",
        files={
            "person_image": ("avatar.png", b"avatar-png", "image/png"),
            "garment_image": ("board.png", b"board-png", "image/png"),
        },
        data=data,
    )


# ---- table ----

def test_every_option_has_a_fixed_english_instruction_and_a_group() -> None:
    assert set(vton_style.STYLE_INSTRUCTIONS) == {
        "TOP_TUCKED_IN", "TOP_UNTUCKED", "SLEEVES_ROLLED", "SLEEVES_LONG", "PANTS_CUFFED", "PANTS_LONG"}
    assert set(vton_style.STYLE_GROUPS) == set(vton_style.STYLE_INSTRUCTIONS)
    texts = list(vton_style.STYLE_INSTRUCTIONS.values())
    assert len(set(texts)) == len(texts)
    assert all(text.isascii() and text.strip() for text in texts)


def test_table_matches_the_backend_table() -> None:
    java = (Path(__file__).resolve().parents[2] / "backend" / "src" / "main" / "java" / "com" / "fashionapp"
            / "domain" / "vton" / "VtonStyleOption.java").read_text(encoding="utf-8")
    backend = {name: text for name, text in re.findall(r'(\w+)\(Group\.\w+, "([^"]+)"\)', java)}
    assert backend == vton_style.STYLE_INSTRUCTIONS
    groups = {name: group for name, group in re.findall(r'(\w+)\(Group\.(\w+), "', java)}
    assert groups == vton_style.STYLE_GROUPS


def test_same_options_in_any_order_give_the_same_instructions() -> None:
    a = vton_style.parse_style_options("PANTS_CUFFED,TOP_TUCKED_IN, SLEEVES_ROLLED")
    b = vton_style.parse_style_options("SLEEVES_ROLLED,PANTS_CUFFED,TOP_TUCKED_IN")
    assert a == b == ["TOP_TUCKED_IN", "SLEEVES_ROLLED", "PANTS_CUFFED"]
    assert vton_style.style_instructions(a) == vton_style.style_instructions(list(reversed(b)))
    assert vton_style.style_instructions(a) == " ".join([
        vton_style.STYLE_PREFIX,
        vton_style.STYLE_INSTRUCTIONS["TOP_TUCKED_IN"],
        vton_style.STYLE_INSTRUCTIONS["SLEEVES_ROLLED"],
        vton_style.STYLE_INSTRUCTIONS["PANTS_CUFFED"],
    ])


def test_blank_is_no_options() -> None:
    assert vton_style.parse_style_options("") == []
    assert vton_style.parse_style_options(" , ") == []
    assert vton_style.style_instructions([]) == ""


@pytest.mark.parametrize("raw", ["TOP_TUCKED", "셔츠는 넣고 소매는 걷어줘", "TOP_TUCKED_IN,TOP_UNTUCKED",
                                 "SLEEVES_LONG,SLEEVES_ROLLED", "PANTS_CUFFED,PANTS_LONG"])
def test_unknown_names_and_pairs_are_rejected(raw: str) -> None:
    with pytest.raises(vton_style.StyleOptionsError):
        vton_style.parse_style_options(raw)


def test_prompt_without_options_is_unchanged() -> None:
    desc = "top: 셔츠"
    assert vton_gemini.build_prompt("outfit", desc, "avatar", []) == vton_gemini.build_prompt("outfit", desc, "avatar")
    assert vton_gemini.build_prompt("outfit", desc, "avatar", None).endswith("The outfit board contains: top: 셔츠.")


# ---- endpoint ----

def test_avatar_outfit_prompt_gets_the_fixed_instructions(api: TestClient, gemini: FakeGemini) -> None:
    response = post(api, "outfit", "SLEEVES_ROLLED,TOP_TUCKED_IN")

    assert response.status_code == 200
    prompt = gemini.calls[0]["contents"][0]
    assert prompt.startswith(vton_gemini.AVATAR_OUTFIT_TRYON_PROMPT)
    assert prompt.endswith(vton_style.style_instructions(["TOP_TUCKED_IN", "SLEEVES_ROLLED"]))
    assert "SLEEVES_ROLLED" not in prompt


def test_photo_outfit_prompt_gets_the_fixed_instructions(api: TestClient, gemini: FakeGemini) -> None:
    assert post(api, "outfit", "PANTS_CUFFED", "photo").status_code == 200
    prompt = gemini.calls[0]["contents"][0]
    assert prompt.startswith(vton_gemini.OUTFIT_TRYON_PROMPT)
    assert vton_style.STYLE_INSTRUCTIONS["PANTS_CUFFED"] in prompt


@pytest.mark.parametrize("style", [None, ""])
def test_no_options_keep_the_earlier_prompt(api: TestClient, gemini: FakeGemini, style: str | None) -> None:
    assert post(api, "outfit", style).status_code == 200
    assert gemini.calls[0]["contents"][0] == vton_gemini.build_prompt(
        "outfit", "top: 흰색 셔츠; bottom: 검정 슬랙스", "avatar")


@pytest.mark.parametrize("style", ["셔츠는 넣어줘", "TOP_TUCKED_IN,TOP_UNTUCKED"])
def test_invalid_options_are_rejected_without_a_call(api: TestClient, gemini: FakeGemini, style: str) -> None:
    assert post(api, "outfit", style).status_code == 400
    assert gemini.calls == []


def test_single_mode_with_options_is_rejected(api: TestClient, gemini: FakeGemini) -> None:
    assert post(api, "single", "SLEEVES_ROLLED", "photo").status_code == 400
    assert gemini.calls == []
