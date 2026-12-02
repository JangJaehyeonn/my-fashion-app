"""FR-34 (2) clothes classification evaluation tool (evals/classify). No network, no torch: predictors are faked."""

from __future__ import annotations

import builtins
import importlib.util
import json
import socket
import sys
from pathlib import Path
from types import ModuleType
from typing import Any

import pytest

CLS_DIR = Path(__file__).resolve().parents[2] / "evals" / "classify"
if str(CLS_DIR) not in sys.path:
    sys.path.insert(0, str(CLS_DIR))

import classify_eval as ce  # noqa: E402


def load_run() -> ModuleType:
    spec = importlib.util.spec_from_file_location("classify_run", CLS_DIR / "run.py")
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def write_json(path: Path, data: Any) -> Path:
    path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    return path


LABELS = [{"file": "b.jpg", "category": "bottom", "color": "검정"}, {"file": "a.png", "category": "TOP", "color": "화이트"}]


def block_network(monkeypatch: pytest.MonkeyPatch) -> list[Any]:
    calls: list[Any] = []

    def blocked(self: socket.socket, address: Any) -> None:
        calls.append(address)
        raise OSError("blocked")

    monkeypatch.setattr(socket.socket, "connect", blocked)
    return calls


# ---- labels ----

def test_labels_are_normalized_and_sorted_by_file() -> None:
    labels = ce.parse_labels(LABELS)
    assert [(l.file, l.category, l.color) for l in labels] == [("a.png", "TOP", "화이트"), ("b.jpg", "BOTTOM", "검정")]


@pytest.mark.parametrize("raw", [
    [],
    [{"file": "a.jpg", "category": "HAT", "color": "블랙"}],
    [{"file": "a.jpg", "category": "TOP", "color": " "}],
    [{"file": "../a.jpg", "category": "TOP", "color": "블랙"}],
    [{"file": "/tmp/a.jpg", "category": "TOP", "color": "블랙"}],
    [{"file": "a.bmp", "category": "TOP", "color": "블랙"}],
    [{"file": "a.jpg", "category": "TOP", "color": "블랙"}, {"file": "a.jpg", "category": "TOP", "color": "블랙"}],
])
def test_bad_labels_are_rejected(raw: Any) -> None:
    with pytest.raises(ce.EvalError):
        ce.parse_labels(raw)


def test_color_synonyms_match() -> None:
    assert ce.normalize_color("검정") == ce.normalize_color("블랙") == ce.normalize_color(" Black ")
    assert ce.normalize_color("남색") == "네이비"
    assert ce.normalize_color("카멜") == "카멜"
    assert ce.normalize_color(None) is None


# ---- scoring ----

def run_of(predictions: dict[str, Any]) -> dict[str, Any]:
    return {"backend": "api", "model": "m", "predictions": predictions}


def test_score_counts_category_color_time_and_confusion() -> None:
    labels = ce.parse_labels(LABELS)
    score = ce.score_run("r", run_of({
        "a.png": {"category": "top", "color": "흰색", "seconds": 1.0},
        "b.jpg": {"category": "OUTER", "color": "블랙", "seconds": 3.0},
    }), labels)
    assert (score.category_hits, score.color_hits, score.photos) == (1, 2, 2)
    assert score.accuracy == 0.5
    assert score.color_rate == 1.0
    assert score.mean_seconds == 2.0
    assert score.confusion == {("TOP", "TOP"): 1, ("BOTTOM", "OUTER"): 1}
    assert [label.file for label, _ in score.wrong] == ["b.jpg"]


def test_failed_or_unknown_category_counts_as_wrong() -> None:
    labels = ce.parse_labels(LABELS)
    score = ce.score_run("r", run_of({
        "a.png": {"category": None, "color": None, "seconds": 9.0, "error": "TimeoutError"},
        "b.jpg": {"category": "SKIRT", "color": "블랙", "seconds": 1.0},
    }), labels)
    assert score.category_hits == 0
    assert score.color_hits == 1
    assert score.confusion == {("TOP", ce.FAILED): 1, ("BOTTOM", ce.FAILED): 1}


def test_missing_prediction_fails_instead_of_calling_out() -> None:
    with pytest.raises(ce.EvalError):
        ce.score_run("r", run_of({"a.png": {"category": "TOP", "color": "화이트"}}), ce.parse_labels(LABELS))


def test_cache_needs_known_backend(tmp_path: Path) -> None:
    path = write_json(tmp_path / "c.json", {"runs": {"x": {"backend": "other", "predictions": {}}}})
    with pytest.raises(ce.EvalError):
        ce.load_cache(path)
    assert ce.load_cache(tmp_path / "none.json") == {"runs": {}}


def test_select_runs_filters_and_rejects_unknown_names() -> None:
    cache = {"runs": {"b": run_of({}), "a": run_of({})}}
    assert list(ce.select_runs(cache, None)) == ["a", "b"]
    assert list(ce.select_runs(cache, ["b"])) == ["b"]
    with pytest.raises(ce.EvalError):
        ce.select_runs(cache, ["c"])
    with pytest.raises(ce.EvalError):
        ce.select_runs({"runs": {}}, None)


# ---- local backend rules ----

def test_pick_category_uses_best_prompt_and_breaks_ties_by_order() -> None:
    assert ce.pick_category([("TOP", 0.2), ("TOP", 0.1), ("SHOES", 0.15)]) == "TOP"
    assert ce.pick_category([("SHOES", 0.3), ("BOTTOM", 0.3)]) == "BOTTOM"


def test_center_box_is_the_middle_half() -> None:
    assert ce.center_box(100, 200) == (25, 50, 75, 150)
    assert ce.center_box(1, 1) == (0, 0, 1, 1)


def test_dominant_color_votes_palette_colors_and_skips_transparent_pixels() -> None:
    pixels = [(10, 10, 10, 255)] * 3 + [(250, 250, 250, 255)] * 2 + [(250, 250, 250, 0)] * 10
    assert ce.dominant_color(pixels) == "블랙"
    assert ce.dominant_color([(32, 42, 80)]) == "네이비"
    assert ce.dominant_color([(0, 0, 0, 0)]) == ce.UNKNOWN_COLOR
    # tie: 블랙 comes before 화이트 in the palette
    assert ce.dominant_color([(0, 0, 0), (255, 255, 255)]) == "블랙"


def test_siglip_prompts_cover_every_category() -> None:
    import siglip_backend

    assert {category for category, _ in siglip_backend.prompt_list()} == set(ce.CATEGORIES)


def test_siglip_without_dependencies_explains_how_to_install(monkeypatch: pytest.MonkeyPatch) -> None:
    import siglip_backend

    real_import = builtins.__import__

    def no_torch(name: str, *args: Any, **kwargs: Any) -> Any:
        if name in ("open_clip", "torch", "PIL"):
            raise ImportError(name)
        return real_import(name, *args, **kwargs)

    monkeypatch.setattr(builtins, "__import__", no_torch)
    with pytest.raises(ce.EvalError, match="requirements-siglip.txt"):
        siglip_backend.load_predictor()


# ---- run.py ----

def test_offline_run_makes_report_without_network(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    calls = block_network(monkeypatch)
    out = tmp_path / "report.md"
    assert load_run().main(["--out", str(out)]) == 0
    report = out.read_text(encoding="utf-8")
    assert calls == []
    assert "torch" not in sys.modules and "open_clip" not in sys.modules
    for text in ("카테고리 정확도", "색 일치율", "사진당 평균 처리 시간", "혼동 행렬", "오분류 목록",
                 "| api:gpt-4o-mini | api |", "| fashion-siglip | fashion-siglip |"):
        assert text in report


def test_report_is_the_same_for_the_same_input(tmp_path: Path) -> None:
    run = load_run()
    first, second = tmp_path / "1.md", tmp_path / "2.md"
    assert run.main(["--out", str(first)]) == 0
    assert run.main(["--out", str(second)]) == 0
    assert first.read_text(encoding="utf-8") == second.read_text(encoding="utf-8")


def test_runs_option_limits_report(tmp_path: Path) -> None:
    out = tmp_path / "r.md"
    assert load_run().main(["--runs", "fashion-siglip", "--out", str(out)]) == 0
    assert "api:gpt-4o-mini" not in out.read_text(encoding="utf-8")


def test_live_api_run_is_stored_under_model_name(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    run = load_run()
    photos = tmp_path / "photos"
    photos.mkdir()
    (photos / "a.png").write_bytes(b"png")
    (photos / "b.jpg").write_bytes(b"jpg")
    labels = write_json(tmp_path / "labels.json", LABELS)
    seen: list[str] = []

    def fake_api(ai_url: str) -> ce.Predictor:
        assert ai_url == "http://127.0.0.1:9999"

        def predict(path: Path) -> dict[str, str]:
            seen.append(path.name)
            if path.name == "b.jpg":
                raise OSError("down")
            return {"category": "TOP", "color": "화이트"}

        return predict

    monkeypatch.setattr(run, "api_predictor", fake_api)
    cache, out = tmp_path / "pred.json", tmp_path / "report.md"
    args = ["--live", "--backend", "api", "--model", "gpt-4.1-mini", "--ai-url", "http://127.0.0.1:9999",
            "--photos", str(photos), "--labels", str(labels), "--cache", str(cache), "--out", str(out)]
    assert run.main(args) == 0
    assert seen == ["a.png", "b.jpg"]
    stored = json.loads(cache.read_text(encoding="utf-8"))["runs"]["api:gpt-4.1-mini"]
    assert stored["backend"] == "api" and stored["model"] == "gpt-4.1-mini"
    assert stored["predictions"]["a.png"]["category"] == "TOP"
    assert stored["predictions"]["b.jpg"]["error"] == "OSError"
    assert "| api:gpt-4.1-mini | api | gpt-4.1-mini | 50.0% (1/2) |" in out.read_text(encoding="utf-8")


def test_live_api_needs_model_label(tmp_path: Path) -> None:
    args = ["--live", "--backend", "api", "--out", str(tmp_path / "r.md")]
    assert load_run().main(args) == 2


def test_live_with_missing_photo_fails_before_calling(tmp_path: Path) -> None:
    labels = ce.parse_labels(LABELS)

    def predict(path: Path) -> dict[str, str]:
        raise AssertionError("must not be called")

    with pytest.raises(ce.EvalError):
        ce.run_live(labels, tmp_path, predict, lambda: 0.0)


def test_live_timing_uses_the_injected_clock(tmp_path: Path) -> None:
    for name in ("a.png", "b.jpg"):
        (tmp_path / name).write_bytes(b"x")
    ticks = iter([0.0, 1.25, 10.0, 10.5])
    predictions = ce.run_live(ce.parse_labels(LABELS), tmp_path, lambda p: {"category": "TOP", "color": "블랙"},
                              lambda: next(ticks))
    assert predictions["a.png"]["seconds"] == 1.25
    assert predictions["b.jpg"]["seconds"] == 0.5


def test_multipart_body_carries_the_image_field(tmp_path: Path) -> None:
    photo = tmp_path / "a.png"
    photo.write_bytes(b"\x89PNG")
    body, boundary = load_run().multipart_body(photo)
    assert body.startswith(f"--{boundary}\r\n".encode())
    assert b'name="image"; filename="a.png"' in body
    assert b"Content-Type: image/png" in body
    assert body.endswith(f"\r\n--{boundary}--\r\n".encode())
