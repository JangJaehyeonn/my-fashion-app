# 평가 도구 (FR-24, FR-34)

유사 옷 검색(FR-11)과 코디 수 규칙 엔진(FR-09)이 사람 판단과 얼마나 맞는지, 옷 분류 모델(FR-34)이 사람 정답과 얼마나 맞는지 재는 오프라인 도구다.
저장소 루트에서 실행하고, 결과는 마크다운 리포트 한 파일로 남는다. 같은 입력이면 리포트도 같다 (실행 시각을 넣지 않는다).
결정 배경은 `docs/adr/0024-eval-tools.md`.

## similarity — 유사 옷 검색

```
python3 evals/similarity/run.py --out similarity-report.md
```

- 입력
  - `--items` 옷 속성 목록 (기본 `sample/items.json`): `id`, `category`(TOP·BOTTOM·SHOES·OUTER·ETC), `color`, `fit`, `material`, `pattern`, `name`.
    사진 없이 속성만 쓴다. 임베딩 문장은 백엔드와 같은 '카테고리 색상 핏 소재 패턴 이름'이다.
  - `--pairs` 정답 쌍 (기본 `sample/pairs.json`): `{"a": id, "b": id, "label": "비슷함" | "다름"}`. 같은 카테고리끼리만 적는다.
  - `--cache` 벡터 캐시 (기본 `sample/vectors.json`): `{"model": ..., "vectors": {임베딩 문장: [숫자...]}}`.
- 리포트: 기준값 0.70~0.95(0.05 간격)별 precision·recall(TP·FP·FN·TN), precision@3, 오판 목록(`--threshold`, 기본 0.85).
  유사도가 기준값과 같으면 '비슷함'으로 본다 (FR-11과 같다).
- **`--live` 없이는 네트워크를 쓰지 않는다.** 캐시에 없는 옷 문장이 있으면 실패하고 `--live`로 다시 만들라고 안내한다.
- `--live --ai-url http://127.0.0.1:8000`: 모든 옷 문장을 AI 서버 `/ai/embed`로 다시 임베딩해 `--cache` 파일을 새로 쓴다.
  OpenAI 키는 AI 서버에만 있으므로 이 도구는 키를 받지 않는다. 실제 수치를 보려면 사람 정답 파일과 함께 별도 캐시 경로를 주고 돌린다.
- `sample/vectors.json`은 **합성 벡터**다 (단어 해시 벡터, 실제 임베딩 아님). CI에서 도구가 돌아가는지만 확인하는 용도이고,
  샘플 리포트의 숫자는 실제 검색 품질을 뜻하지 않는다. 샘플 옷 목록을 바꾸면 `python3 evals/similarity/make_sample_cache.py`로 다시 만든다.

## combos — 코디 규칙

```
python3 evals/combos/run.py --out combos-report.md
```

- 입력
  - `--combos` 조합 파일 (기본 `sample/combos.json`):
    `{"id": ..., "label": "어울림" | "안 어울림", "items": {"top": {...}, "bottom": {...}, "shoes": {...}, "outer": {...}?}}`.
    옷마다 `color`, `season`, `pattern`, `fit`, `material`, `name`(설명용)을 쓴다.
  - `--rules` 규칙 파일 (기본 백엔드 `backend/src/main/resources/rules/combo-rules.json`). 규칙 파일 후보를 바꿔 넣어 비교할 수 있다.
- 엔진 판정: 조합 안의 모든 두 벌 쌍이 FR-09 규칙상 충돌하지 않으면 '어울림'.
- 리포트: 일치율, 사람×엔진 표, 불일치 조합 목록(엔진이 본 충돌 근거 포함).
- 규칙 적용은 Python으로 다시 구현했다. `combos/parity_cases.json`을 백엔드 `ComboRulesEvalParityTest`와
  `ai-server/tests/test_evals_combos.py`가 함께 확인해 두 구현이 어긋나면 테스트가 실패한다.

## classify — 옷 분류 모델 비교 (FR-34)

같은 옷 사진 묶음으로 옷 분류 백엔드(모델)들을 비교한다. 결정 배경은 `docs/adr/0027-classify-model-eval.md`.

```
python3 evals/classify/run.py --out classify-report.md
```

인자 없이 돌리면 저장소의 **합성 샘플**(`sample/labels.json`, `sample/predictions.json`)로 리포트를 만든다.
샘플 숫자는 지어낸 값이라 모델 품질을 뜻하지 않는다. CI는 이 샘플로 리포트가 만들어지는지만 확인한다.

### 1. 사진 폴더와 labels.json 만들기
1. `evals/classify/photos/`에 옷 사진을 넣는다 (jpg·jpeg·png·webp·gif, 10MB 이하, 한 장에 옷 한 벌).
   이 폴더와 `evals/` 아래 사진 파일은 `.gitignore`에 있어 **커밋되지 않는다**. 사람 얼굴·개인 정보가 찍힌 사진은 쓰지 않는다.
   카테고리마다 비슷한 장수(예: 20장 이상씩)를 넣으면 혼동 행렬을 읽기 쉽다.
2. 같은 폴더에 `labels.json`을 사람이 직접 쓴다. 사진마다 한 항목:
   ```json
   [
     {"file": "tee-white-01.jpg", "category": "TOP", "color": "화이트"},
     {"file": "shoes/loafer-01.png", "category": "SHOES", "color": "브라운"}
   ]
   ```
   - `file`: 사진 폴더 기준 상대 경로 (`..`·절대 경로 불가, 중복 불가)
   - `category`: `TOP`·`BOTTOM`·`OUTER`·`SHOES`·`ETC` 중 하나. 기준은 AI 서버 분류 프롬프트와 같다
     (원피스는 TOP, 가디건·블레이저는 OUTER, 가방·모자·액세서리는 ETC).
   - `color`: 대표 색 한 단어 (한국어, 예: 블랙·화이트·그레이·네이비·블루·베이지·브라운·카키).
     같은 뜻의 이름(검정=블랙, 흰색=화이트, 남색=네이비 등, `classify_eval.py`의 `COLOR_SYNONYMS`)은 같은 색으로 본다.

### 2. 백엔드별 실행 명령
`--live`일 때만 실제로 예측하고, 결과를 예측 캐시(`--cache`)에 실행 이름(`--name`, 기본 아래 참고)으로 저장한 뒤 리포트를 만든다.
같은 캐시에 실행을 여러 개 쌓으면 리포트 한 파일에서 나란히 비교된다. 캐시도 `photos/` 안에 두면 커밋되지 않는다.

- **api** — AI 서버 `/ai/clothes/classify` (OpenAI). AI 서버를 먼저 띄운다 (`docker compose up -d ai-server`).
  ```
  python3 evals/classify/run.py --live --backend api --model gpt-4o-mini --photos evals/classify/photos --labels evals/classify/photos/labels.json --cache evals/classify/photos/predictions.json --out classify-report.md
  ```
  - 이 도구는 API 키를 받지 않는다. 모델은 AI 서버의 `AI_MODEL_CLASSIFY` 환경변수로 정해지고,
    `--model`은 그 값을 리포트에 적기 위한 이름표다 (실행 이름 기본값 `api:<모델>`). 둘이 같도록 직접 맞춘다.
  - `--ai-url`(기본 `http://127.0.0.1:8000`)로 AI 서버 주소를 바꿀 수 있다. 호출 실패한 사진은 '실패'로 기록되어 틀린 것으로 센다.
- **fashion-siglip** — Marqo-FashionSigLIP(Apache-2.0)을 로컬 CPU로 실행. 처음 한 번 의존성을 설치한다 (AI 서버와 별도, 가상환경 권장):
  ```
  python3 -m pip install -r evals/classify/requirements-siglip.txt
  python3 evals/classify/run.py --live --backend fashion-siglip --photos evals/classify/photos --labels evals/classify/photos/labels.json --cache evals/classify/photos/predictions.json --out classify-report.md
  ```
  - 첫 실행 때 Hugging Face에서 모델 가중치를 받는다 (이후 로컬 캐시 사용).
  - 카테고리: 카테고리별 영어 문장(예: "a photo of a hoodie") 중 사진과 가장 비슷한 문장의 카테고리 (제로샷).
  - 색: 사진 가운데(가로·세로 절반) 영역 픽셀을 정해진 색표(`COLOR_PALETTE`)의 가장 가까운 색으로 바꿔 가장 많은 색 (투명 배경 픽셀 제외).

### 3. 모델을 바꿔 가며 비교하는 순서
1. 위 1번대로 사진 폴더와 `labels.json`을 만든다.
2. 로컬 기준선: `--backend fashion-siglip`으로 한 번 돌린다.
3. `ai-server/.env`의 `AI_MODEL_CLASSIFY`를 비워 두고(기본 gpt-4o-mini) AI 서버를 띄운 뒤 `--backend api --model gpt-4o-mini`로 돌린다.
4. `AI_MODEL_CLASSIFY`를 비교할 모델(예: `gpt-4.1-mini`)로 바꾸고 AI 서버를 다시 띄운다
   (`docker compose up -d --force-recreate ai-server`. 코드가 바뀌지 않았으면 이미지 재빌드는 필요 없다).
   `--backend api --model gpt-4.1-mini`로 돌린다. 모델마다 3~4를 반복한다. 매번 같은 `--cache`를 쓰면 실행이 쌓인다.
5. 마지막 리포트에서 요약 표(정확도·색 일치율·사진당 평균 시간)를 비교하고, 혼동 행렬과 오분류 목록으로 어떤 옷에서 틀리는지 본다.
   리포트는 `--live` 없이 언제든 다시 만들 수 있다 (`--runs api:gpt-4o-mini,fashion-siglip`으로 일부만 고를 수도 있다).
6. 고른 모델은 운영 AI 서버의 `AI_MODEL_CLASSIFY`에 넣는다. 사진이나 `labels.json`을 바꾸면 각 실행을 `--live`로 다시 돌린다
   (캐시에 없는 사진이 있으면 리포트가 실패하고 다시 돌리라고 안내한다).

- 리포트: 실행별 카테고리 정확도, 색 일치율, 사진당 평균 처리 시간(호출 실패 포함), 카테고리 혼동 행렬, 오분류 목록. 실행 시각은 넣지 않는다.
- **`--live` 없이는 네트워크도 torch도 쓰지 않는다.** 캐시만 읽는다.

### AI 서버 작업별 모델 환경변수 (FR-34)
`ai-server/.env`에 넣는다. 비워 두거나 없으면 괄호 안의 기본값(이전과 같은 모델)을 쓴다. 바꾼 뒤 AI 서버를 다시 띄워야 반영된다.

| 변수 | 작업 | 기본값 |
| --- | --- | --- |
| `AI_MODEL_CLASSIFY` | 옷 분류 `/ai/clothes/classify` | gpt-4o-mini |
| `AI_MODEL_SELECT` | 코디 후보 선택 `/ai/outfits/recommend/closet` (옷장 없는 상황 추천 `/ai/outfits/recommend/situation`도 같은 값) | gpt-4o-mini |
| `AI_MODEL_REASON` | 살까 말까 이유 문장 `/ai/purchase-check/explain` | gpt-4o-mini |
| `AI_MODEL_DIAGNOSIS` | 코디 진단 `/ai/diagnosis` | gpt-4o |

## CI
인수 테스트(`acceptance/phase4/test_fr24.py`)가 인자 없이 similarity·combos 도구를 돌려 샘플(캐시 기반)로만 확인한다.
classify는 `ai-server/tests/test_evals_classify.py`가 샘플 캐시로 리포트 생성과 네트워크 미사용을 확인한다.
단위 테스트는 `ai-server/tests/test_evals_*.py`에 있다.
