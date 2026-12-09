"""FR-36 (2) virtual try-on comparison tool (evals/vton). Tiny fake PNGs are made in code; no network is used."""

from __future__ import annotations

import base64
import importlib.util
import json
import socket
import struct
import sys
import zlib
from pathlib import Path
from types import ModuleType
from typing import Any

import pytest

VTON_DIR = Path(__file__).resolve().parents[2] / "evals" / "vton"
if str(VTON_DIR) not in sys.path:
    sys.path.insert(0, str(VTON_DIR))

import vton_eval as ve  # noqa: E402

PRICES = {"checked": "2026-12-09", "currency": "USD",
          "models": {"gemini-2.5-flash-image": {"per_image": 0.039}, "gemini-3-pro-image": {"per_image": 0.134},
                     "idm-vton": {"per_image": 0.0}}}
PAIRS = [
    {"id": "p2", "person": "people/b.png", "garment": "clothes/knit.png", "garment_desc": "블랙 니트"},
    {"id": "p1", "person": "people/a.png", "garment": "clothes/shirt.png", "garment_desc": "화이트 셔츠"},
]


def tiny_png(rgb: tuple[int, int, int]) -> bytes:
    """A valid 1x1 PNG, so no image files have to live in the repository."""
    def chunk(kind: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    header = struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0)
    pixels = zlib.compress(b"\x00" + bytes(rgb))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", pixels) + chunk(b"IEND", b"")


def write_json(path: Path, data: Any) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    return path


def load_run() -> ModuleType:
    spec = importlib.util.spec_from_file_location("vton_run", VTON_DIR / "run.py")
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def block_network(monkeypatch: pytest.MonkeyPatch) -> list[Any]:
    calls: list[Any] = []

    def blocked(self: socket.socket, address: Any) -> None:
        calls.append(address)
        raise OSError("blocked")

    monkeypatch.setattr(socket.socket, "connect", blocked)
    return calls


@pytest.fixture
def workspace(tmp_path: Path) -> dict[str, Path]:
    """Photos, pairs.json, prices.json and a cache with two runs (one with a failure), all made in code."""
    photos = tmp_path / "photos"
    for rel, rgb in (("people/a.png", (200, 180, 160)), ("people/b.png", (180, 160, 140)),
                     ("clothes/shirt.png", (250, 250, 250)), ("clothes/knit.png", (10, 10, 10))):
        (photos / rel).parent.mkdir(parents=True, exist_ok=True)
        (photos / rel).write_bytes(tiny_png(rgb))
    results = photos / "results"
    for run, pair in (("gemini-2.5-flash-image", "p1"), ("gemini-2.5-flash-image", "p2"), ("idm-vton", "p1")):
        (results / run).mkdir(parents=True, exist_ok=True)
        (results / run / f"{pair}.png").write_bytes(tiny_png((1, 2, 3)))
    cache = write_json(photos / "runs.json", {"runs": {
        "idm-vton": {"results": {
            "p1": {"ok": True, "seconds": 20.0, "image": "results/idm-vton/p1.png"},
            "p2": {"ok": False, "seconds": 4.0, "error": "HTTP 503"},
        }},
        "gemini-2.5-flash-image": {"results": {
            "p1": {"ok": True, "seconds": 6.0, "image": "results/gemini-2.5-flash-image/p1.png"},
            "p2": {"ok": True, "seconds": 8.0, "image": "results/gemini-2.5-flash-image/p2.png"},
        }},
    }})
    return {"photos": photos, "pairs": write_json(photos / "pairs.json", PAIRS), "cache": cache,
            "prices": write_json(tmp_path / "prices.json", PRICES), "results": results, "out": tmp_path / "r.html"}


def cli_args(ws: dict[str, Path], *extra: str) -> list[str]:
    return ["--photos", str(ws["photos"]), "--pairs", str(ws["pairs"]), "--cache", str(ws["cache"]),
            "--results", str(ws["results"]), "--prices", str(ws["prices"]), "--out", str(ws["out"]), *extra]


# ---- pairs and prices ----

def test_pairs_are_sorted_by_id() -> None:
    pairs = ve.parse_pairs(PAIRS)
    assert [(p.id, p.person, p.garment, p.garment_desc) for p in pairs] == [
        ("p1", "people/a.png", "clothes/shirt.png", "화이트 셔츠"), ("p2", "people/b.png", "clothes/knit.png", "블랙 니트")]


@pytest.mark.parametrize("raw", [
    [],
    [{"id": "a b", "person": "a.png", "garment": "b.png"}],
    [{"id": "a", "person": "../a.png", "garment": "b.png"}],
    [{"id": "a", "person": "/tmp/a.png", "garment": "b.png"}],
    [{"id": "a", "person": "a.png", "garment": "b.bmp"}],
    [{"id": "a", "person": "a.png"}],
    [{"id": "a", "person": "a.png", "garment": "b.png"}, {"id": "a", "person": "c.png", "garment": "d.png"}],
])
def test_bad_pairs_are_rejected(raw: Any) -> None:
    with pytest.raises(ve.EvalError):
        ve.parse_pairs(raw)


def test_unit_price_matches_model_name_prefix() -> None:
    assert ve.unit_price("gemini-3-pro-image", PRICES) == 0.134
    assert ve.unit_price("gemini-3-pro-image-preview", PRICES) == 0.134
    assert ve.unit_price("gemini:gemini-2.5-flash-image", PRICES) == 0.039
    assert ve.unit_price("kolors", PRICES) is None


def test_repository_prices_cover_the_compared_models() -> None:
    prices = ve.load_prices(VTON_DIR / "prices.json")
    assert prices["checked"]
    for model in ("gemini-2.5-flash-image", "gemini-3.1-flash-image", "gemini-3-pro-image", "idm-vton"):
        assert ve.unit_price(model, prices) is not None


def test_prices_need_checked_date(tmp_path: Path) -> None:
    with pytest.raises(ve.EvalError):
        ve.load_prices(write_json(tmp_path / "p.json", {"models": {}}))


# ---- summary ----

def test_summary_counts_success_time_and_cost(workspace: dict[str, Path]) -> None:
    pairs = ve.parse_pairs(PAIRS)
    cache = ve.load_cache(workspace["cache"])
    idm = ve.summarize("idm-vton", cache["runs"]["idm-vton"], pairs, PRICES)
    gemini = ve.summarize("gemini-2.5-flash-image", cache["runs"]["gemini-2.5-flash-image"], pairs, PRICES)
    assert (idm.ok, idm.failed, idm.mean_seconds, idm.total_cost) == (1, 1, 12.0, 0.0)
    assert (gemini.ok, gemini.failed, gemini.mean_seconds, gemini.unit_price, gemini.total_cost) == (
        2, 0, 7.0, 0.039, 0.078)


def test_missing_result_fails_instead_of_calling_out(workspace: dict[str, Path]) -> None:
    run = {"results": {"p1": {"ok": True, "seconds": 1.0, "image": "x.png"}}}
    with pytest.raises(ve.EvalError, match="--live"):
        ve.summarize("r", run, ve.parse_pairs(PAIRS), PRICES)


# ---- report from cache ----

def test_offline_report_has_photos_counts_time_cost_and_totals(workspace: dict[str, Path],
                                                               monkeypatch: pytest.MonkeyPatch) -> None:
    calls = block_network(monkeypatch)
    run = load_run()
    monkeypatch.setattr(run, "api_tryon", lambda url: pytest.fail("must not build a live caller"))

    assert run.main(cli_args(workspace)) == 0

    report = workspace["out"].read_text(encoding="utf-8")
    assert calls == []
    for text in ("전신 사진", "옷 사진", "성공", "실패", "장당 평균 처리 시간", "장당 예상 비용", "예상 비용 합계",
                 "확인 날짜 2026-12-09", "<td>합계</td>", "HTTP 503"):
        assert text in report
    assert "<tr><td>gemini-2.5-flash-image</td><td>2</td><td>0</td><td>7.00초</td><td>0.0390 USD</td><td>0.0780 USD</td></tr>" in report
    assert "<tr><td>idm-vton</td><td>1</td><td>1</td><td>12.00초</td><td>0.0000 USD</td><td>0.0000 USD</td></tr>" in report
    assert "<td>합계</td><td>3</td><td>1</td><td>9.50초</td><td>-</td><td>0.0780 USD</td>" in report
    # 2 pairs x (person + garment) + 3 successful results, embedded in the single HTML file
    assert report.count('<img src="data:image/png;base64,') == 2 * 2 + 3
    assert base64.b64encode(tiny_png((10, 10, 10))).decode("ascii") in report


def test_report_is_the_same_for_the_same_cache(workspace: dict[str, Path]) -> None:
    run = load_run()
    assert run.main(cli_args(workspace)) == 0
    first = workspace["out"].read_text(encoding="utf-8")
    assert run.main(cli_args(workspace)) == 0
    assert workspace["out"].read_text(encoding="utf-8") == first


def test_runs_option_limits_report(workspace: dict[str, Path]) -> None:
    assert load_run().main(cli_args(workspace, "--runs", "idm-vton")) == 0
    assert "gemini-2.5-flash-image" not in workspace["out"].read_text(encoding="utf-8")


def test_empty_cache_fails_with_guidance(workspace: dict[str, Path]) -> None:
    workspace["cache"].unlink()
    assert load_run().main(cli_args(workspace)) == 2


# ---- --live ----

def test_live_run_saves_images_and_appends_to_cache(workspace: dict[str, Path], monkeypatch: pytest.MonkeyPatch) -> None:
    run = load_run()
    seen: list[tuple[str, str, str]] = []

    def fake_api(ai_url: str) -> ve.TryOn:
        assert ai_url == "http://127.0.0.1:9999"

        def tryon(person: Path, garment: Path, desc: str) -> bytes:
            seen.append((person.name, garment.name, desc))
            if desc == "블랙 니트":
                raise OSError("down")
            return tiny_png((5, 5, 5))

        return tryon

    monkeypatch.setattr(run, "api_tryon", fake_api)
    assert run.main(cli_args(workspace, "--live", "--name", "gemini-3-pro-image", "--ai-url",
                             "http://127.0.0.1:9999")) == 0

    assert seen == [("a.png", "shirt.png", "화이트 셔츠"), ("b.png", "knit.png", "블랙 니트")]
    runs = json.loads(workspace["cache"].read_text(encoding="utf-8"))["runs"]
    assert set(runs) == {"idm-vton", "gemini-2.5-flash-image", "gemini-3-pro-image"}
    stored = runs["gemini-3-pro-image"]["results"]
    assert stored["p1"]["ok"] is True and stored["p1"]["image"] == "results/gemini-3-pro-image/p1.png"
    assert (workspace["results"] / "gemini-3-pro-image" / "p1.png").read_bytes() == tiny_png((5, 5, 5))
    assert stored["p2"] == {"ok": False, "seconds": stored["p2"]["seconds"], "error": "OSError"}
    assert "<td>gemini-3-pro-image</td><td>1</td><td>1</td>" in workspace["out"].read_text(encoding="utf-8")


def test_live_needs_a_name(workspace: dict[str, Path]) -> None:
    assert load_run().main(cli_args(workspace, "--live")) == 2


def test_live_with_missing_photo_fails_before_calling(tmp_path: Path) -> None:
    def tryon(person: Path, garment: Path, desc: str) -> bytes:
        raise AssertionError("must not be called")

    with pytest.raises(ve.EvalError):
        ve.run_live(ve.parse_pairs(PAIRS), tmp_path, tmp_path / "out", tmp_path, "r", tryon, lambda: 0.0)


def test_live_timing_uses_the_injected_clock(workspace: dict[str, Path]) -> None:
    ticks = iter([0.0, 1.25, 10.0, 10.5])
    results = ve.run_live(ve.parse_pairs(PAIRS), workspace["photos"], workspace["results"], workspace["photos"],
                          "r", lambda p, g, d: b"\xff\xd8jpeg", lambda: next(ticks))
    assert results["p1"] == {"ok": True, "seconds": 1.25, "image": "results/r/p1.jpg"}
    assert results["p2"]["seconds"] == 0.5


def test_http_errors_are_recorded_by_status() -> None:
    import urllib.error

    error = urllib.error.HTTPError("http://127.0.0.1/ai/vton", 503, "x", {}, None)  # type: ignore[arg-type]
    assert ve.failure_label(error) == "HTTP 503"
    assert ve.failure_label(TimeoutError()) == "TimeoutError"


def test_multipart_body_carries_both_images_and_description(workspace: dict[str, Path]) -> None:
    photos = workspace["photos"]
    body, boundary = load_run().multipart_body(photos / "people/a.png", photos / "clothes/shirt.png", "화이트 셔츠")
    assert body.startswith(f"--{boundary}\r\n".encode())
    assert b'name="person_image"; filename="a.png"' in body
    assert b'name="garment_image"; filename="shirt.png"' in body
    assert 'name="garment_desc"\r\n\r\n화이트 셔츠\r\n'.encode() in body
    assert body.endswith(f"--{boundary}--\r\n".encode())
