"""FR-34 clothes classification model comparison. Usage (from the repository root):

    python3 evals/classify/run.py --out report.md
    python3 evals/classify/run.py --live --backend api --model gpt-4o-mini \
        --photos evals/classify/photos --labels evals/classify/photos/labels.json \
        --cache evals/classify/photos/predictions.json --out report.md
    python3 evals/classify/run.py --live --backend fashion-siglip --photos ... --labels ... --cache ... --out report.md

Without --live nothing is called: predictions come from the cache file only and the report is rebuilt from it.
With --live one run (one backend, one model) predicts every labelled photo and is stored in the cache under --name.
The 'api' backend calls the AI server /ai/clothes/classify (the OpenAI key and AI_MODEL_CLASSIFY live there; this
tool takes no key). The 'fashion-siglip' backend runs Marqo-FashionSigLIP locally on CPU.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import uuid
from pathlib import Path

from classify_eval import (BACKENDS, PHOTO_TYPES, EvalError, Predictor, dump_cache, load_cache, parse_labels,
                           render_report, run_live, score_run, select_runs)

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
SAMPLE = HERE / "sample"
LIVE_TIMEOUT_S = 60


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="옷 분류 모델 비교 평가 (FR-34)")
    parser.add_argument("--labels", type=Path, default=SAMPLE / "labels.json", help="사람 정답 labels.json")
    parser.add_argument("--cache", type=Path, default=SAMPLE / "predictions.json", help="예측 결과 캐시 JSON")
    parser.add_argument("--out", type=Path, required=True, help="리포트(마크다운) 경로")
    parser.add_argument("--runs", default="", help="리포트에 넣을 실행 이름(쉼표 구분). 비우면 캐시의 모든 실행")
    parser.add_argument("--live", action="store_true", help="사진으로 실제 예측을 해서 캐시에 실행 하나를 저장한다")
    parser.add_argument("--backend", choices=BACKENDS, help="--live에서 쓸 백엔드")
    parser.add_argument("--model", default="", help="--live --backend api: AI 서버에 설정한 AI_MODEL_CLASSIFY 값(기록용)")
    parser.add_argument("--name", default="", help="캐시에 저장할 실행 이름 (기본: api:<모델> 또는 fashion-siglip)")
    parser.add_argument("--photos", type=Path, default=HERE / "photos", help="--live에서 읽을 사진 폴더")
    parser.add_argument("--ai-url", default="http://127.0.0.1:8000", help="--live --backend api에서 쓸 AI 서버 주소")
    return parser.parse_args(argv)


def display(path: Path) -> str:
    resolved = path.resolve()
    return resolved.relative_to(REPO).as_posix() if resolved.is_relative_to(REPO) else path.as_posix()


def multipart_body(path: Path) -> tuple[bytes, str]:
    boundary = f"wearon-eval-{uuid.uuid4().hex}"
    content_type = PHOTO_TYPES[path.suffix.lower()]
    head = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"image\"; filename=\"{path.name}\"\r\n"
            f"Content-Type: {content_type}\r\n\r\n").encode("utf-8")
    return head + path.read_bytes() + f"\r\n--{boundary}--\r\n".encode("utf-8"), boundary


def api_predictor(ai_url: str) -> Predictor:
    import urllib.request  # imported only for --live

    url = f"{ai_url.rstrip('/')}/ai/clothes/classify"

    def predict(path: Path) -> dict[str, str]:
        body, boundary = multipart_body(path)
        request = urllib.request.Request(url, data=body, method="POST",
                                         headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
        with urllib.request.urlopen(request, timeout=LIVE_TIMEOUT_S) as response:  # noqa: S310 (operator URL)
            data = json.loads(response.read().decode("utf-8"))
        return {"category": data.get("category"), "color": data.get("color")}

    return predict


def live_run(args: argparse.Namespace) -> tuple[str, Predictor, str]:
    """(run name, predictor, model label) for --live. Heavy imports happen only here."""
    if args.backend == "api":
        if not args.model.strip():
            raise EvalError("--backend api에는 AI 서버에 설정한 모델 이름을 --model로 적어 주세요 (예: gpt-4o-mini).")
        model = args.model.strip()
        return args.name or f"api:{model}", api_predictor(args.ai_url), model
    if args.backend == "fashion-siglip":
        import siglip_backend  # torch/open_clip are loaded only for this backend

        return args.name or "fashion-siglip", siglip_backend.load_predictor(), siglip_backend.MODEL_LABEL
    raise EvalError(f"--live에는 --backend({'·'.join(BACKENDS)})가 필요합니다.")


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    try:
        labels = parse_labels(json.loads(args.labels.read_text(encoding="utf-8")))
        cache = load_cache(args.cache)
        names = [n.strip() for n in args.runs.split(",") if n.strip()]
        if args.live:
            name, predict, model = live_run(args)
            predictions = run_live(labels, args.photos, predict, time.perf_counter)
            cache["runs"][name] = {"backend": args.backend, "model": model, "predictions": predictions}
            args.cache.write_text(dump_cache(cache), encoding="utf-8")
            failed = sum(1 for p in predictions.values() if p.get("error"))
            print(f"실행 {name}: 사진 {len(predictions)}장 예측 (실패 {failed}장), 캐시 저장: {args.cache}")
        scores = [score_run(name, run, labels) for name, run in select_runs(cache, names).items()]
    except (EvalError, OSError, KeyError, json.JSONDecodeError) as e:
        print(f"평가 실패: {e}", file=sys.stderr)
        return 2
    report = render_report(labels, scores, {"labels": display(args.labels), "cache": display(args.cache)})
    args.out.write_text(report, encoding="utf-8")
    print(f"리포트를 만들었습니다: {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
