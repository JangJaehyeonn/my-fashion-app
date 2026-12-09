"""FR-36 virtual try-on engine comparison. Usage (from the repository root):

    python3 evals/vton/run.py --out vton-report.html
    python3 evals/vton/run.py --live --name gemini-2.5-flash-image --out vton-report.html

Without --live nothing is called: the HTML report is rebuilt from the result cache only.
With --live every pair in pairs.json is sent to the AI server /ai/vton once, result images are saved under --results
and one run is stored in the cache under --name. The engine and model are chosen on the AI server (VTON_ENGINE,
VTON_GEMINI_MODEL); --name only records which one was running. This tool takes no API key.
"""

from __future__ import annotations

import argparse
import base64
import json
import sys
import time
import uuid
from pathlib import Path
from typing import Any

from vton_eval import (PHOTO_TYPES, EvalError, Pair, TryOn, dump_cache, load_cache, load_prices, parse_pairs,
                       render_report, run_live, select_runs, summarize)

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
PHOTOS = HERE / "photos"
LIVE_TIMEOUT_S = 300


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="가상 피팅 엔진 비교 평가 (FR-36)")
    parser.add_argument("--photos", type=Path, default=PHOTOS, help="전신·옷 사진 폴더 (pairs.json 경로의 기준)")
    parser.add_argument("--pairs", type=Path, default=PHOTOS / "pairs.json", help="비교할 쌍 목록 pairs.json")
    parser.add_argument("--cache", type=Path, default=PHOTOS / "runs.json", help="실행 결과 목록 캐시 JSON")
    parser.add_argument("--results", type=Path, default=PHOTOS / "results", help="--live 결과 이미지 저장 폴더")
    parser.add_argument("--prices", type=Path, default=HERE / "prices.json", help="모델별 장당 단가 파일")
    parser.add_argument("--out", type=Path, required=True, help="리포트(HTML) 경로")
    parser.add_argument("--runs", default="", help="리포트에 넣을 실행 이름(쉼표 구분). 비우면 캐시의 모든 실행")
    parser.add_argument("--live", action="store_true", help="AI 서버 /ai/vton을 불러 실행 하나를 캐시에 저장한다")
    parser.add_argument("--name", default="", help="--live: 이번 실행의 엔진·모델 이름 (예: gemini-3-pro-image, idm-vton)")
    parser.add_argument("--ai-url", default="http://127.0.0.1:8000", help="--live에서 쓸 AI 서버 주소")
    return parser.parse_args(argv)


def display(path: Path) -> str:
    resolved = path.resolve()
    return resolved.relative_to(REPO).as_posix() if resolved.is_relative_to(REPO) else path.as_posix()


def file_part(boundary: str, field: str, path: Path) -> bytes:
    head = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"{field}\"; filename=\"{path.name}\"\r\n"
            f"Content-Type: {PHOTO_TYPES[path.suffix.lower()]}\r\n\r\n").encode("utf-8")
    return head + path.read_bytes() + b"\r\n"


def multipart_body(person: Path, garment: Path, garment_desc: str) -> tuple[bytes, str]:
    boundary = f"wearon-eval-{uuid.uuid4().hex}"
    desc = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"garment_desc\"\r\n\r\n"
            f"{garment_desc}\r\n").encode("utf-8")
    body = file_part(boundary, "person_image", person) + file_part(boundary, "garment_image", garment) + desc
    return body + f"--{boundary}--\r\n".encode("utf-8"), boundary


def api_tryon(ai_url: str) -> TryOn:
    import urllib.request  # imported only for --live

    url = f"{ai_url.rstrip('/')}/ai/vton"

    def tryon(person: Path, garment: Path, garment_desc: str) -> bytes:
        body, boundary = multipart_body(person, garment, garment_desc)
        request = urllib.request.Request(url, data=body, method="POST",
                                         headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
        with urllib.request.urlopen(request, timeout=LIVE_TIMEOUT_S) as response:  # noqa: S310 (operator URL)
            data = json.loads(response.read().decode("utf-8"))
        return base64.b64decode(data["resultImageBase64"])

    return tryon


def live(args: argparse.Namespace, pairs: list[Pair], cache: dict[str, Any]) -> None:
    name = args.name.strip()
    if not name:
        raise EvalError("--live에는 AI 서버에 설정한 엔진·모델 이름을 --name으로 적어 주세요 (예: gemini-2.5-flash-image).")
    results = run_live(pairs, args.photos, args.results, args.cache.parent, name, api_tryon(args.ai_url),
                       time.perf_counter)
    cache["runs"][name] = {"results": results}
    args.cache.parent.mkdir(parents=True, exist_ok=True)
    args.cache.write_text(dump_cache(cache), encoding="utf-8")
    failed = sum(1 for result in results.values() if not result["ok"])
    print(f"실행 {name}: {len(results)}쌍 (실패 {failed}쌍), 캐시 저장: {args.cache}")


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    try:
        pairs = parse_pairs(json.loads(args.pairs.read_text(encoding="utf-8")))
        cache = load_cache(args.cache)
        prices = load_prices(args.prices)
        if args.live:
            live(args, pairs, cache)
        runs = select_runs(cache, [n.strip() for n in args.runs.split(",") if n.strip()])
        summaries = [summarize(name, run, pairs, prices) for name, run in runs.items()]
    except (EvalError, OSError, KeyError, json.JSONDecodeError) as e:
        print(f"평가 실패: {e}", file=sys.stderr)
        return 2
    meta = {"pairs": display(args.pairs), "cache": display(args.cache), "prices": display(args.prices)}
    report = render_report(pairs, summaries, runs, prices, args.photos, args.cache.parent, meta)
    args.out.write_text(report, encoding="utf-8")
    print(f"리포트를 만들었습니다: {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
