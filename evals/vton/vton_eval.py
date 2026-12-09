"""FR-36 (2) virtual try-on engine comparison: pairs, result cache, cost/time summary and the HTML report.

Standard library only. Nothing here touches the network: the live try-on call is injected by run.py.
"""

from __future__ import annotations

import base64
import html
import json
import re
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
from typing import Any

PHOTO_TYPES: dict[str, str] = {
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".png": "image/png",
    ".webp": "image/webp",
    ".gif": "image/gif",
}
MAX_PHOTO_BYTES = 10 * 1024 * 1024  # same limit as the AI server /ai/vton
PAIR_ID = re.compile(r"^[A-Za-z0-9_-]+$")

# (person path, garment path, garment_desc) -> result image bytes
TryOn = Callable[[Path, Path, str], bytes]
Clock = Callable[[], float]


class EvalError(Exception):
    """Bad input or cache; the message is shown to the operator in Korean."""


@dataclass(frozen=True)
class Pair:
    id: str
    person: str
    garment: str
    garment_desc: str


@dataclass(frozen=True)
class RunSummary:
    name: str
    ok: int
    failed: int
    mean_seconds: float
    total_seconds: float
    unit_price: float | None
    total_cost: float | None

    @property
    def attempts(self) -> int:
        return self.ok + self.failed


# ---- inputs ----

def check_photo_path(value: Any, pair_id: str, field: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise EvalError(f"pairs.json '{pair_id}'의 {field}가 비어 있습니다.")
    path = PurePosixPath(value.strip())
    if path.is_absolute() or ".." in path.parts:
        raise EvalError(f"pairs.json '{pair_id}'의 {field}는 사진 폴더 기준 상대 경로여야 합니다: {value}")
    if path.suffix.lower() not in PHOTO_TYPES:
        raise EvalError(f"pairs.json '{pair_id}'의 {field} 확장자는 {', '.join(PHOTO_TYPES)} 중 하나여야 합니다: {value}")
    return path.as_posix()


def parse_pairs(raw: Any) -> list[Pair]:
    if not isinstance(raw, list) or not raw:
        raise EvalError("pairs.json은 비어 있지 않은 목록이어야 합니다.")
    pairs: dict[str, Pair] = {}
    for item in raw:
        if not isinstance(item, dict):
            raise EvalError("pairs.json의 항목은 객체여야 합니다.")
        pair_id = str(item.get("id", "")).strip()
        if not PAIR_ID.match(pair_id):
            raise EvalError(f"pairs.json의 id는 영문·숫자·-·_만 쓸 수 있습니다: '{pair_id}'")
        if pair_id in pairs:
            raise EvalError(f"pairs.json에 같은 id가 두 번 있습니다: {pair_id}")
        desc = item.get("garment_desc", "")
        if not isinstance(desc, str):
            raise EvalError(f"pairs.json '{pair_id}'의 garment_desc는 문자열이어야 합니다.")
        pairs[pair_id] = Pair(pair_id, check_photo_path(item.get("person"), pair_id, "person"),
                              check_photo_path(item.get("garment"), pair_id, "garment"), desc.strip())
    return [pairs[key] for key in sorted(pairs)]


def load_cache(path: Path) -> dict[str, Any]:
    if not path.exists():
        return {"runs": {}}
    data = json.loads(path.read_text(encoding="utf-8"))
    runs = data.get("runs") if isinstance(data, dict) else None
    if not isinstance(runs, dict):
        raise EvalError(f"결과 캐시 형식이 아닙니다 ({{\"runs\": {{...}}}} 필요): {path}")
    for name, run in runs.items():
        if not isinstance(run, dict) or not isinstance(run.get("results"), dict):
            raise EvalError(f"결과 캐시의 실행 '{name}'에 results가 없습니다.")
    return data


def dump_cache(cache: dict[str, Any]) -> str:
    return json.dumps(cache, ensure_ascii=False, indent=2, sort_keys=True) + "\n"


def load_prices(path: Path) -> dict[str, Any]:
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or not isinstance(data.get("models"), dict) or not data.get("checked"):
        raise EvalError(f"단가 파일에는 checked(확인 날짜)와 models가 있어야 합니다: {path}")
    for model, entry in data["models"].items():
        if not isinstance(entry, dict) or not isinstance(entry.get("per_image"), (int, float)):
            raise EvalError(f"단가 파일의 '{model}'에 per_image(장당 단가) 숫자가 없습니다.")
    return data


def unit_price(run_name: str, prices: dict[str, Any]) -> float | None:
    """Price per image for a run: the longest price key the run name (or its part after the last ':') starts with.

    'gemini-3-pro-image-preview' and 'gemini:gemini-3-pro-image' both use the 'gemini-3-pro-image' price.
    """
    models = prices["models"]
    model = run_name.rsplit(":", 1)[-1]
    keys = [key for key in models if model.startswith(key)]
    return float(models[max(keys, key=len)]["per_image"]) if keys else None


def select_runs(cache: dict[str, Any], names: list[str] | None) -> dict[str, Any]:
    runs = cache["runs"]
    if not runs:
        raise EvalError("결과 캐시에 실행이 없습니다. 먼저 --live --name <엔진·모델>로 실행을 하나 만드세요.")
    if not names:
        return {name: runs[name] for name in sorted(runs)}
    unknown = [name for name in names if name not in runs]
    if unknown:
        raise EvalError(f"결과 캐시에 없는 실행입니다: {', '.join(unknown)}")
    return {name: runs[name] for name in names}


# ---- live run ----

def image_suffix(data: bytes) -> str:
    if data.startswith(b"\xff\xd8"):
        return ".jpg"
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return ".webp"
    if data[:4] == b"GIF8":
        return ".gif"
    return ".png"


def safe_dir_name(run_name: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]", "_", run_name)


def check_photos(pairs: list[Pair], photos: Path) -> None:
    for pair in pairs:
        for rel in (pair.person, pair.garment):
            path = photos / rel
            if not path.is_file():
                raise EvalError(f"사진이 없습니다: {path}")
            if path.stat().st_size > MAX_PHOTO_BYTES:
                raise EvalError(f"사진이 10MB를 넘습니다: {path}")


def run_live(pairs: list[Pair], photos: Path, results_dir: Path, base_dir: Path, run_name: str,
             tryon: TryOn, clock: Clock) -> dict[str, dict[str, Any]]:
    """Calls tryon for every pair, saves result images and returns cache entries (image paths relative to base_dir)."""
    check_photos(pairs, photos)
    out_dir = results_dir / safe_dir_name(run_name)
    out_dir.mkdir(parents=True, exist_ok=True)
    results: dict[str, dict[str, Any]] = {}
    for pair in pairs:
        start = clock()
        try:
            image = tryon(photos / pair.person, photos / pair.garment, pair.garment_desc)
        except Exception as e:  # noqa: BLE001 - every failure is recorded, the run goes on
            results[pair.id] = {"ok": False, "seconds": round(clock() - start, 3), "error": failure_label(e)}
            continue
        seconds = round(clock() - start, 3)
        target = out_dir / f"{pair.id}{image_suffix(image)}"
        target.write_bytes(image)
        results[pair.id] = {"ok": True, "seconds": seconds, "image": relative_to(target, base_dir)}
    return results


def failure_label(error: Exception) -> str:
    code = getattr(error, "code", None)
    return f"HTTP {code}" if isinstance(code, int) else type(error).__name__


def relative_to(path: Path, base: Path) -> str:
    resolved, base_resolved = path.resolve(), base.resolve()
    if resolved.is_relative_to(base_resolved):
        return resolved.relative_to(base_resolved).as_posix()
    return resolved.as_posix()


# ---- summary ----

def summarize(name: str, run: dict[str, Any], pairs: list[Pair], prices: dict[str, Any]) -> RunSummary:
    results = run["results"]
    missing = [pair.id for pair in pairs if pair.id not in results]
    if missing:
        raise EvalError(f"실행 '{name}'에 결과가 없는 쌍이 있습니다 ({', '.join(missing)}). "
                        "pairs.json을 바꿨다면 이 실행을 --live로 다시 돌리세요.")
    picked = [results[pair.id] for pair in pairs]
    ok = sum(1 for result in picked if result.get("ok"))
    total_seconds = round(sum(float(result.get("seconds", 0.0)) for result in picked), 3)
    price = unit_price(name, prices)
    return RunSummary(name=name, ok=ok, failed=len(picked) - ok,
                      mean_seconds=round(total_seconds / len(picked), 3), total_seconds=total_seconds,
                      unit_price=price, total_cost=None if price is None else round(price * ok, 4))


# ---- report ----

def fmt_money(value: float | None, currency: str) -> str:
    return "단가 없음" if value is None else f"{value:.4f} {currency}"


def data_uri(path: Path) -> str | None:
    if not path.is_file() or path.suffix.lower() not in PHOTO_TYPES:
        return None
    encoded = base64.b64encode(path.read_bytes()).decode("ascii")
    return f"data:{PHOTO_TYPES[path.suffix.lower()]};base64,{encoded}"


def image_cell(path: Path, caption: str) -> str:
    uri = data_uri(path)
    body = f'<img src="{uri}" alt="{html.escape(caption)}">' if uri else '<span class="miss">이미지 없음</span>'
    return f"<td>{body}<div class=\"cap\">{html.escape(caption)}</div></td>"


def result_cell(result: dict[str, Any], base_dir: Path) -> str:
    seconds = f"{float(result.get('seconds', 0.0)):.2f}초"
    if not result.get("ok"):
        reason = html.escape(str(result.get("error", "실패")))
        return f'<td class="fail">실패<div class="cap">{reason} · {seconds}</div></td>'
    return image_cell(base_dir / str(result.get("image", "")), seconds)


def summary_rows(summaries: list[RunSummary], currency: str) -> list[str]:
    rows = [f"<tr><td>{html.escape(s.name)}</td><td>{s.ok}</td><td>{s.failed}</td><td>{s.mean_seconds:.2f}초</td>"
            f"<td>{fmt_money(s.unit_price, currency)}</td><td>{fmt_money(s.total_cost, currency)}</td></tr>"
            for s in summaries]
    attempts = sum(s.attempts for s in summaries)
    mean = sum(s.total_seconds for s in summaries) / attempts if attempts else 0.0
    priced = [s.total_cost for s in summaries if s.total_cost is not None]
    total_cost = fmt_money(round(sum(priced), 4), currency) if priced else "단가 없음"
    rows.append(f"<tr class=\"total\"><td>합계</td><td>{sum(s.ok for s in summaries)}</td>"
                f"<td>{sum(s.failed for s in summaries)}</td><td>{mean:.2f}초</td><td>-</td><td>{total_cost}</td></tr>")
    return rows


def comparison_rows(pairs: list[Pair], runs: dict[str, Any], photos: Path, base_dir: Path) -> list[str]:
    rows = []
    for pair in pairs:
        cells = [f"<td>{html.escape(pair.id)}<div class=\"cap\">{html.escape(pair.garment_desc)}</div></td>",
                 image_cell(photos / pair.person, pair.person), image_cell(photos / pair.garment, pair.garment)]
        cells += [result_cell(run["results"][pair.id], base_dir) for run in runs.values()]
        rows.append("<tr>" + "".join(cells) + "</tr>")
    return rows


STYLE = """body{font-family:sans-serif;margin:24px}table{border-collapse:collapse;margin-bottom:24px}
td,th{border:1px solid #ccc;padding:6px;vertical-align:top;text-align:center}img{max-width:200px;max-height:260px}
.cap{font-size:12px;color:#555}.fail{background:#fdecec}.miss{color:#999}.total{font-weight:bold}"""


def render_report(pairs: list[Pair], summaries: list[RunSummary], runs: dict[str, Any], prices: dict[str, Any],
                  photos: Path, base_dir: Path, meta: dict[str, str]) -> str:
    currency = str(prices.get("currency", "USD"))
    run_heads = "".join(f"<th>{html.escape(name)}</th>" for name in runs)
    unpriced = [s.name for s in summaries if s.unit_price is None]
    lines = [
        "<!DOCTYPE html>", '<html lang="ko"><head><meta charset="utf-8"><title>가상 피팅 엔진 비교 (FR-36)</title>',
        f"<style>{STYLE}</style></head><body>",
        "<h1>가상 피팅 엔진 비교 (FR-36)</h1>",
        f"<p>쌍 {len(pairs)}개 · 실행 {len(runs)}개 · pairs: {html.escape(meta['pairs'])} · "
        f"캐시: {html.escape(meta['cache'])}</p>",
        "<h2>실행별 요약</h2>",
        "<table><tr><th>실행</th><th>성공</th><th>실패</th><th>장당 평균 처리 시간</th>"
        "<th>장당 예상 비용</th><th>예상 비용 합계</th></tr>",
        *summary_rows(summaries, currency), "</table>",
        f"<p>단가: {html.escape(meta['prices'])} (확인 날짜 {html.escape(str(prices['checked']))}). "
        "예상 비용 = 장당 단가 × 성공 장수 (실패한 호출은 0으로 본다). 처리 시간은 실패한 호출을 포함한 평균이다.</p>",
    ]
    if unpriced:
        lines.append(f"<p>단가 파일에 없는 실행(합계에서 제외): {html.escape(', '.join(unpriced))}</p>")
    lines += [
        "<h2>사진 비교</h2>",
        f"<table><tr><th>쌍</th><th>전신 사진</th><th>옷 사진</th>{run_heads}</tr>",
        *comparison_rows(pairs, runs, photos, base_dir), "</table>",
        "</body></html>",
    ]
    return "\n".join(lines) + "\n"
