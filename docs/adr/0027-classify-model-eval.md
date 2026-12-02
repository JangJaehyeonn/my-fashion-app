# 0027. 작업별 AI 모델 환경변수와 옷 분류 모델 비교 도구

- 상태: 채택
- 날짜: 2026-12-02
- 관련: FR-34, #89 (FR-24 평가 도구 ADR 0024의 후속)

## 배경
출시 전에 옷 분류 모델을 숫자로 비교해 골라야 한다. 지금 AI 서버는 모델 이름이 코드에 박혀 있어(분류·추천·이유 gpt-4o-mini,
진단 gpt-4o) 바꿔 보려면 코드를 고쳐야 한다. 비교 대상에는 OpenAI 모델들 외에, 호출 비용이 없는 로컬 패션 특화 모델도 넣고 싶다.
제약: OpenAI 키는 AI 서버에만 둔다, 테스트·CI에서 실제 AI를 부르지 않는다, 실제 옷 사진은 저장소에 넣지 않는다,
같은 입력이면 같은 리포트여야 한다, AI 서버 이미지를 무겁게 만들지 않는다.

## 결정
- AI 서버 `Settings`에 작업별 모델 이름 4개를 둔다: `AI_MODEL_CLASSIFY`·`AI_MODEL_SELECT`·`AI_MODEL_REASON`·`AI_MODEL_DIAGNOSIS`.
  없거나 빈 값이면 이전 코드의 모델을 기본값으로 쓴다. 옷장 없는 상황 추천(`/ai/outfits/recommend/situation`)은
  별도 변수를 만들지 않고 코디 선택과 같은 `AI_MODEL_SELECT`를 쓴다 (같은 '코디 추천' 작업이고 기본값도 같다).
- `evals/classify/`에 표준 라이브러리 스크립트(`run.py`, `classify_eval.py`)로 비교 도구를 만든다 (FR-24 도구와 같은 구조).
  입력은 사람이 정답을 단 사진 폴더 + `labels.json`(file·category·color), 출력은 마크다운 리포트 한 파일.
  예측 결과는 '실행'(백엔드 + 모델) 단위로 예측 캐시 JSON에 쌓고, 리포트는 캐시만으로 만든다. 처리 시간도 캐시에 저장해 리포트가 결정적이다.
- 백엔드 두 종류:
  - `api`: AI 서버 `/ai/clothes/classify`를 부른다. 모델은 AI 서버의 `AI_MODEL_CLASSIFY`로 바꾸고, 도구는 키를 받지 않는다.
    `--model`은 리포트용 이름표다.
  - `fashion-siglip`: Marqo-FashionSigLIP을 로컬 CPU에서 제로샷으로 돌린다. 카테고리는 카테고리별 영어 문장들과의 유사도 최댓값,
    색은 사진 가운데 절반 영역 픽셀을 고정 색표의 가장 가까운 색으로 투표하는 규칙이다 (투명 픽셀 제외, 동점은 색표 순서).
- 로컬 모델 후보로 Marqo-FashionSigLIP을 고른 이유: Apache-2.0이라 상업 앱에서도 쓸 수 있고, 패션 상품 이미지로 학습한 SigLIP이라
  일반 CLIP보다 옷 종류 구분에 유리하며, ViT-B 크기라 GPU 없이 CPU로 사진당 1초 안팎에 돌릴 수 있다. open_clip으로 바로 불러온다.
- FashionSigLIP 의존성(open_clip, CPU용 torch, transformers, timm, Pillow)은 `evals/classify/requirements-siglip.txt`로 분리하고
  AI 서버 `requirements.txt`·이미지에는 넣지 않는다. `siglip_backend.py`는 `--live --backend fashion-siglip`일 때만 import한다.
- 실제 사진은 `evals/classify/photos/`(정답·캐시 포함)와 `evals/**` 이미지 확장자를 `.gitignore`에 넣어 커밋하지 않는다.
  저장소에는 사진 없는 합성 샘플(`sample/labels.json`, `sample/predictions.json`)만 두고, CI는 이것으로 리포트 생성만 확인한다.

## 검토한 대안
| 대안 | 장점 | 단점 | 버린 이유 |
| --- | --- | --- | --- |
| 모델 이름 하나(`AI_MODEL`)로 전부 바꾸기 | 설정이 단순 | 분류만 바꿔 비교할 수 없고 진단(gpt-4o)과 기본값이 다름 | 요구사항이 작업별 설정 |
| 도구가 OpenAI를 직접 호출하며 `--model`로 모델 지정 | AI 서버 재시작 없이 비교 | 키가 AI 서버 밖으로 나가고, 실제 서비스 프롬프트·후처리와 달라질 수 있음 | 키는 AI 서버에만 둔다 |
| FashionSigLIP을 AI 서버에 넣기 | 운영에서 바로 사용 | torch로 이미지가 수 GB 커짐, 아직 채택 전 | 비교 단계에서는 평가 도구 전용으로 충분 |
| 일반 CLIP(OpenAI ViT-B/32) 또는 FashionCLIP | 자료가 많음 | 패션 제로샷 성능이 FashionSigLIP보다 낮다고 보고됨, FashionCLIP은 라이선스 확인 부담 | 비교 후보 하나로 충분, 필요하면 백엔드 추가 |
| 색도 SigLIP 제로샷("a black shirt")으로 고르기 | 배경·조명에 덜 민감할 수 있음 | 색 이름 문장 수가 늘고 결과 설명이 어려움 | 요구사항이 '중앙 영역 대표 픽셀 색 규칙' |
| 처리 시간을 리포트 생성 때 측정 | 구현 단순 | 같은 입력이어도 리포트가 매번 달라짐 | 결정적 리포트 조건 위반 |

## 결과
- AI 서버 재시작만으로 작업별 모델을 바꿀 수 있고, 값을 주지 않으면 동작이 이전과 같다.
- 같은 사진·정답으로 OpenAI 모델들과 로컬 모델을 정확도·색 일치율·처리 시간으로 나란히 비교할 수 있다. 캐시가 있으면 리포트는 몇 초 안에 다시 만든다.
- 감수하는 점: `api` 실행의 `--model` 이름표와 AI 서버 실제 설정이 같은지는 사람이 맞춰야 한다. 처리 시간은 실행한 컴퓨터·네트워크에 좌우된다.
  FashionSigLIP 경로(`siglip_backend.py`)는 torch가 무거워 CI에서 실제로 돌리지 않는다 (색·카테고리 선택 규칙만 단위 테스트).
- 다시 볼 조건: 로컬 모델을 운영에 채택하기로 하면 AI 서버 이미지·배포 구조를 새 ADR로 정한다. 색 일치율이 낮으면 색표나 영역 규칙을 고친다.
