"""FR-34 clothes classification evaluation (standard library only).

Reads human labels (photo file, category, color) and a prediction cache holding one or more runs
(e.g. 'api:gpt-4o-mini', 'fashion-siglip'), then reports per run: category accuracy, color match rate,
mean seconds per photo, a category confusion matrix and the misclassified photos.
Deterministic: same files in, same report out (no run time in the report).

The color rule used by the local 'fashion-siglip' backend also lives here so it can be tested without PIL/torch.
"""

from __future__ import annotations

import json
from collections import Counter
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
from typing import Any, Callable, Iterable

CATEGORIES: tuple[str, ...] = ("TOP", "BOTTOM", "OUTER", "SHOES", "ETC")
BACKENDS: tuple[str, ...] = ("api", "fashion-siglip")
PHOTO_TYPES: dict[str, str] = {".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".png": "image/png",
                               ".webp": "image/webp", ".gif": "image/gif"}
FAILED = "실패"
UNKNOWN_COLOR = "기타"

# Color names that mean the same color. Both labels and predictions are mapped to the first (canonical) name.
COLOR_SYNONYMS: dict[str, tuple[str, ...]] = {
    "블랙": ("검정", "검정색", "검은색", "black"),
    "화이트": ("흰색", "하얀색", "하양", "white"),
    "그레이": ("회색", "차콜", "gray", "grey", "charcoal"),
    "네이비": ("남색", "navy"),
    "블루": ("파랑", "파란색", "청색", "blue"),
    "스카이블루": ("하늘색", "skyblue"),
    "레드": ("빨강", "빨간색", "red"),
    "핑크": ("분홍", "분홍색", "pink"),
    "베이지": ("beige",),
    "브라운": ("갈색", "brown"),
    "카키": ("khaki",),
    "그린": ("초록", "초록색", "녹색", "green"),
    "옐로우": ("노랑", "노란색", "yellow"),
    "오렌지": ("주황", "주황색", "orange"),
    "퍼플": ("보라", "보라색", "purple"),
    "버건디": ("와인", "burgundy"),
}
_CANONICAL_COLOR: dict[str, str] = {
    alias: name for name, aliases in COLOR_SYNONYMS.items() for alias in (name.lower(), *aliases)
}

# Representative RGB per color for the rule-based color of the local backend. Order breaks vote ties.
COLOR_PALETTE: tuple[tuple[str, tuple[int, int, int]], ...] = (
    ("블랙", (20, 20, 20)),
    ("화이트", (245, 245, 245)),
    ("그레이", (128, 128, 128)),
    ("네이비", (30, 40, 75)),
    ("블루", (45, 95, 200)),
    ("스카이블루", (140, 190, 235)),
    ("레드", (195, 30, 40)),
    ("핑크", (240, 165, 185)),
    ("베이지", (215, 195, 160)),
    ("브라운", (110, 70, 40)),
    ("카키", (110, 110, 60)),
    ("그린", (40, 130, 60)),
    ("옐로우", (240, 210, 50)),
    ("오렌지", (240, 130, 40)),
    ("퍼플", (120, 60, 150)),
    ("버건디", (110, 20, 45)),
)
CENTER_FRACTION = 0.5  # the middle half of width and height, where the piece usually is
MIN_ALPHA = 128  # pixels more transparent than this (removed background) do not vote

Prediction = dict[str, Any]  # {"category": str | None, "color": str | None, "seconds": float, "error"?: str}
Predictor = Callable[[Path], dict[str, str]]


class EvalError(ValueError):
    """Input files are malformed or inconsistent. The message is shown to the user."""


@dataclass(frozen=True)
class Label:
    file: str
    category: str
    color: str


@dataclass(frozen=True)
class RunScore:
    name: str
    backend: str
    model: str
    photos: int
    category_hits: int
    color_hits: int
    mean_seconds: float | None
    confusion: dict[tuple[str, str], int]
    wrong: list[tuple[Label, Prediction]]

    @property
    def accuracy(self) -> float:
        return self.category_hits / self.photos

    @property
    def color_rate(self) -> float:
        return self.color_hits / self.photos


def normalize_color(value: Any) -> str | None:
    if not isinstance(value, str) or not value.strip():
        return None
    key = "".join(value.split()).lower()
    return _CANONICAL_COLOR.get(key, key)


def _check_file(raw_file: Any) -> str:
    file = str(raw_file or "").strip()
    path = PurePosixPath(file)
    if not file or path.is_absolute() or ".." in path.parts or "\\" in file:
        raise EvalError(f"labels.json의 file은 사진 폴더 안의 상대 경로여야 합니다: {file!r}")
    if path.suffix.lower() not in PHOTO_TYPES:
        raise EvalError(f"지원하지 않는 사진 형식입니다 (jpg·jpeg·png·webp·gif만): {file}")
    return file


def parse_labels(raw_labels: Any) -> list[Label]:
    if not isinstance(raw_labels, list) or not raw_labels:
        raise EvalError("labels.json은 비어 있지 않은 배열이어야 합니다.")
    labels: dict[str, Label] = {}
    for raw in raw_labels:
        if not isinstance(raw, dict):
            raise EvalError("labels.json의 항목은 {file, category, color} 객체여야 합니다.")
        file = _check_file(raw.get("file"))
        category = str(raw.get("category", "")).strip().upper()
        color = raw.get("color")
        if file in labels:
            raise EvalError(f"labels.json에 같은 사진이 두 번 있습니다: {file}")
        if category not in CATEGORIES:
            raise EvalError(f"사진 {file}의 category는 {'·'.join(CATEGORIES)} 중 하나여야 합니다: {category}")
        if normalize_color(color) is None:
            raise EvalError(f"사진 {file}의 color가 비어 있습니다.")
        labels[file] = Label(file, category, str(color).strip())
    return [labels[f] for f in sorted(labels)]


def load_cache(path: Path) -> dict[str, Any]:
    if not path.is_file():
        return {"runs": {}}
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or not isinstance(data.get("runs"), dict):
        raise EvalError(f"예측 캐시 형식이 올바르지 않습니다: {path}")
    for name, run in data["runs"].items():
        if not isinstance(run, dict) or run.get("backend") not in BACKENDS or not isinstance(run.get("predictions"), dict):
            raise EvalError(f"예측 캐시의 실행 {name}에 backend({'·'.join(BACKENDS)})나 predictions가 없습니다.")
    return data


def dump_cache(cache: dict[str, Any]) -> str:
    runs = {name: cache["runs"][name] for name in sorted(cache["runs"])}
    for run in runs.values():
        run["predictions"] = dict(sorted(run["predictions"].items()))
    return json.dumps({"runs": runs}, ensure_ascii=False, indent=1) + "\n"


def select_runs(cache: dict[str, Any], names: list[str] | None) -> dict[str, dict[str, Any]]:
    runs: dict[str, dict[str, Any]] = cache["runs"]
    if not names:
        if not runs:
            raise EvalError("예측 캐시에 실행 결과가 없습니다 (--live로 먼저 만드세요).")
        return {name: runs[name] for name in sorted(runs)}
    missing = [n for n in names if n not in runs]
    if missing:
        raise EvalError(f"예측 캐시에 없는 실행 이름입니다: {', '.join(missing)}")
    return {name: runs[name] for name in sorted(set(names))}


def run_live(labels: list[Label], photos: Path, predict: Predictor, clock: Callable[[], float],
             on_error: tuple[type[BaseException], ...] = (OSError, ValueError)) -> dict[str, Prediction]:
    """--live: predicts every labelled photo once, timing each call with the injected clock."""
    missing = [label.file for label in labels if not (photos / label.file).is_file()]
    if missing:
        raise EvalError(f"사진 폴더에 없는 사진이 {len(missing)}장 있습니다: {missing[0]}")
    predictions: dict[str, Prediction] = {}
    for label in labels:
        start = clock()
        try:
            result = predict(photos / label.file)
            prediction: Prediction = {"category": result.get("category"), "color": result.get("color")}
        except on_error as e:
            prediction = {"category": None, "color": None, "error": type(e).__name__}
        prediction["seconds"] = round(clock() - start, 3)
        predictions[label.file] = prediction
    return predictions


def score_run(name: str, run: dict[str, Any], labels: list[Label]) -> RunScore:
    predictions: dict[str, Prediction] = run["predictions"]
    missing = [label.file for label in labels if label.file not in predictions]
    if missing:
        raise EvalError(f"실행 {name}의 예측 캐시에 없는 사진이 {len(missing)}장 있습니다 "
                        f"(--live로 다시 만드세요): {missing[0]}")
    confusion: Counter[tuple[str, str]] = Counter()
    category_hits = color_hits = 0
    seconds: list[float] = []
    wrong: list[tuple[Label, Prediction]] = []
    for label in labels:
        prediction = predictions[label.file]
        guess = predicted_category(prediction)
        confusion[(label.category, guess)] += 1
        category_ok = guess == label.category
        color_ok = normalize_color(prediction.get("color")) == normalize_color(label.color)
        category_hits += category_ok
        color_hits += color_ok
        if isinstance(prediction.get("seconds"), (int, float)):
            seconds.append(float(prediction["seconds"]))
        if not (category_ok and color_ok):
            wrong.append((label, prediction))
    mean = sum(seconds) / len(seconds) if seconds else None
    return RunScore(name, run["backend"], str(run.get("model") or "알 수 없음"), len(labels), category_hits,
                    color_hits, mean, dict(confusion), wrong)


def predicted_category(prediction: Prediction) -> str:
    """The predicted category, '실패' when the call failed or the value is outside the five categories."""
    category = prediction.get("category")
    if prediction.get("error") or not isinstance(category, str):
        return FAILED
    upper = category.strip().upper()
    return upper if upper in CATEGORIES else FAILED


# ---- local backend rules (pure; PIL-dependent code is in siglip_backend.py) ----

def pick_category(scores: Iterable[tuple[str, float]]) -> str:
    """Category whose best prompt is most similar to the photo. Ties go to the earlier category in CATEGORIES."""
    best: dict[str, float] = {}
    for category, score in scores:
        best[category] = max(score, best.get(category, score))
    if not best:
        raise EvalError("카테고리 점수가 없습니다.")
    return max(CATEGORIES, key=lambda c: (best.get(c, float("-inf")), -CATEGORIES.index(c)))


def center_box(width: int, height: int, fraction: float = CENTER_FRACTION) -> tuple[int, int, int, int]:
    """(left, top, right, bottom) of the centered region covering `fraction` of each side (at least 1 px)."""
    w = max(1, round(width * fraction))
    h = max(1, round(height * fraction))
    left = (width - w) // 2
    top = (height - h) // 2
    return left, top, left + w, top + h


def nearest_color(rgb: tuple[int, int, int]) -> str:
    def distance(entry: tuple[str, tuple[int, int, int]]) -> int:
        return sum((a - b) ** 2 for a, b in zip(rgb, entry[1]))

    return min(COLOR_PALETTE, key=distance)[0]  # min keeps the first entry on ties


def dominant_color(pixels: Iterable[tuple[int, ...]]) -> str:
    """Most common palette color among the (RGB or RGBA) pixels; transparent pixels are skipped."""
    votes: Counter[str] = Counter()
    for pixel in pixels:
        if len(pixel) == 4 and pixel[3] < MIN_ALPHA:
            continue
        votes[nearest_color((pixel[0], pixel[1], pixel[2]))] += 1
    if not votes:
        return UNKNOWN_COLOR
    order = [name for name, _ in COLOR_PALETTE]
    return max(votes, key=lambda name: (votes[name], -order.index(name)))


# ---- report ----

def _pct(value: float) -> str:
    return f"{value * 100:.1f}%"


def _seconds(value: float | None) -> str:
    return "-" if value is None else f"{value:.3f}"


def _confusion_lines(score: RunScore) -> list[str]:
    columns = list(CATEGORIES) + ([FAILED] if any(g == FAILED for _, g in score.confusion) else [])
    lines = ["| 정답 \\ 예측 | " + " | ".join(columns) + " |", "| --- |" + " --- |" * len(columns)]
    for truth in CATEGORIES:
        cells = [str(score.confusion.get((truth, guess), 0)) for guess in columns]
        lines.append(f"| {truth} | " + " | ".join(cells) + " |")
    return lines


def _wrong_lines(score: RunScore) -> list[str]:
    if not score.wrong:
        return ["오분류 없음."]
    lines = ["| 사진 | 정답 | 예측 | 틀린 항목 |", "| --- | --- | --- | --- |"]
    for label, prediction in score.wrong:
        guess = predicted_category(prediction)
        if prediction.get("error"):
            shown, what = f"{FAILED} ({prediction['error']})", FAILED
        else:
            shown = f"{guess} / {prediction.get('color') or '-'}"
            category_wrong = guess != label.category
            color_wrong = normalize_color(prediction.get("color")) != normalize_color(label.color)
            what = "카테고리·색" if category_wrong and color_wrong else ("카테고리" if category_wrong else "색")
        lines.append(f"| {label.file} | {label.category} / {label.color} | {shown} | {what} |")
    return lines


def render_report(labels: list[Label], scores: list[RunScore], sources: dict[str, str]) -> str:
    by_category = Counter(label.category for label in labels)
    lines = [
        "# 옷 분류 모델 비교 리포트 (FR-34)",
        "",
        f"- 정답: `{sources['labels']}` (사진 {len(labels)}장: "
        + ", ".join(f"{c} {by_category.get(c, 0)}" for c in CATEGORIES) + ")",
        f"- 예측 캐시: `{sources['cache']}`",
        "- 모든 실행은 같은 사진 목록으로 채점한다. 색은 같은 색 이름(예: 검정=블랙)으로 맞춘 뒤 비교한다.",
        "- 처리 시간은 `--live`로 예측할 때 사진 한 장당 걸린 시간(초)을 캐시에 저장한 값의 평균이다.",
        "",
        "## 요약",
        "",
        "| 실행 | 백엔드 | 모델 | 카테고리 정확도 | 색 일치율 | 사진당 평균 처리 시간(초) |",
        "| --- | --- | --- | --- | --- | --- |",
    ]
    for s in scores:
        lines.append(f"| {s.name} | {s.backend} | {s.model} | {_pct(s.accuracy)} ({s.category_hits}/{s.photos}) "
                     f"| {_pct(s.color_rate)} ({s.color_hits}/{s.photos}) | {_seconds(s.mean_seconds)} |")
    for s in scores:
        lines += ["", f"## {s.name}", "", "### 카테고리 혼동 행렬", ""]
        lines += _confusion_lines(s)
        lines += ["", f"### 오분류 목록 ({len(s.wrong)}장)", ""]
        lines += _wrong_lines(s)
    return "\n".join(lines) + "\n"
