# 0029. 가상 피팅 엔진 선택(VTON_ENGINE)과 Gemini 연결, 엔진 비교 도구

- 상태: 채택
- 날짜: 2026-12-09
- 관련: FR-36, #101 (FR-34 작업별 모델 환경변수 ADR 0027의 후속)

## 배경
가상 피팅(`/ai/vton`)은 HF Space IDM-VTON을 부른다. IDM-VTON은 비상업 라이선스라 출시 때 쓸 수 없으므로,
출시 전에 상업적으로 쓸 수 있는 엔진 후보(Gemini 이미지 모델)를 같은 사진으로 비교해 골라야 한다.
제약: 기본 동작은 바뀌지 않는다, 키는 AI 서버 환경변수로만 받는다, 실패하면 백엔드·앱의 기존 실패 처리가 그대로 일어나야 한다,
테스트·CI에서 외부 AI를 부르지 않는다, 실제 사진은 저장소에 넣지 않는다, 같은 캐시면 같은 리포트여야 한다.

## 결정
- AI 서버 `Settings`에 `VTON_ENGINE`(`idm`|`gemini`, 기본·빈 값 `idm`), `VTON_GEMINI_MODEL`(기본 `gemini-2.5-flash-image`),
  `GEMINI_API_KEY`(선택)를 둔다. `VTON_ENGINE=gemini`인데 키가 없거나 비어 있으면, 또는 엔진 값을 모르면
  `Settings` 검증에서 빠진·틀린 변수 이름을 한국어로 알리고 기동을 멈춘다 (ADR 0028의 `ANTHROPIC_API_KEY`와 같은 방식).
- 엔진 분기는 `vton_service.virtual_try_on()` 한 곳에서 한다. IDM 경로는 이전 코드 그대로(`_idm_try_on`)이고,
  Gemini 경로는 `app/services/vton_gemini.py`에 둔다. 라우터는 업로드의 MIME 형식을 함께 넘긴다.
- Gemini 호출: `client.aio.models.generate_content(model, contents=[고정 지시문, 전신 사진, 옷 사진], config)`.
  `response_modalities=["IMAGE"]`로 이미지만 받는다. 지시문은 고정 영어 문장이고(얼굴·체형·자세·배경 유지, 옷의 색·무늬·로고 유지),
  `garment_desc`는 넣지 않는다 (요구사항이 '두 이미지 + 고정 지시문'이고 사진으로 충분하다).
  해상도는 모델 이름 앞부분으로 정한 가장 작은 값을 쓴다: `gemini-3.1-flash-image` → `512`, `gemini-3-pro-image` → `1K`,
  `gemini-2.5-flash-image`는 옵션이 없어 보내지 않는다. 미리보기 이름(`-preview`)도 앞부분이 같으면 같은 규칙이다.
- 응답의 첫 후보에서 첫 이미지 부분(`inline_data`)을 base64로 돌려준다. 이미지가 없으면(텍스트만, 후보 없음,
  `finish_reason=IMAGE_SAFETY`, `prompt_feedback.block_reason`) 예외를 올린다. SDK 오류도 그대로 올린다.
  라우터가 모든 예외를 IDM 실패와 같은 503(`가상 피팅 생성에 실패했습니다: ...`)으로 바꾸므로 백엔드·앱의 기존 실패 처리가 그대로 일어난다.
- Gemini 클라이언트는 처음 Gemini 경로를 탈 때 한 번만 만든다 (IDM 엔진이면 만들지 않는다).
- 의존성: 공식 Google Gen AI 파이썬 SDK를 `google-genai==3.8.0`으로 고정한다. 인증·재시도·요청/응답 타입(이미지 부분, 차단 사유)을
  직접 구현하지 않기 위해서이고, 버전 고정으로 SDK 변경이 요청 형식을 조용히 바꾸지 않게 한다.
  예전 `google-generativeai` 패키지는 지원이 끝난 SDK라 쓰지 않는다.
- 평가 도구 `evals/vton/`은 표준 라이브러리만 쓴다 (FR-24·FR-34 도구와 같은 구조: `run.py` + `vton_eval.py`).
  `--live`일 때만 AI 서버 `/ai/vton`을 부르고, 결과 이미지는 `photos/results/<실행>/`에, 실행(이름=`--name`)은 결과 캐시 JSON에 쌓는다.
  엔진·모델은 AI 서버 환경변수로 바꾸고 도구는 키를 받지 않는다. 리포트는 사진을 data URI로 넣은 HTML 한 파일이고,
  처리 시간은 캐시에 저장된 값만 쓰므로 같은 캐시면 같은 리포트다.
- 예상 비용은 `evals/vton/prices.json`(모델별 장당 단가, 확인 날짜 `checked`, 출처)의 단가 × 성공 장수로 계산한다.
  실행 이름의 앞부분이 가장 길게 맞는 단가 항목을 쓴다.
- 실제 사진·pairs.json·결과·캐시(`evals/vton/photos/`)와 `evals/**/*.html` 리포트는 `.gitignore`에 넣는다.
  CI는 코드로 만든 1×1 PNG와 캐시로 리포트 생성만 확인한다.

## 검토한 대안
| 대안 | 장점 | 단점 | 버린 이유 |
| --- | --- | --- | --- |
| httpx로 Gemini REST API 직접 호출 | 의존성 추가 없음 | 인증·오류 구분·응답 구조를 직접 유지 | 공식 SDK가 더 안전하고 짧음 |
| 구 SDK `google-generativeai` | 자료가 많음 | 지원 종료, 새 이미지 옵션(`image_config`) 없음 | 요구사항이 공식 Gen AI SDK |
| Gemini 실패를 다른 상태 코드(예: 502·422)로 구분 | 원인 구분이 쉬움 | 백엔드·앱 실패 처리가 달라짐 | 요구사항이 'HF Space 실패와 같은 오류' |
| 모델 이름에 `gemini-`가 있으면 자동으로 Gemini 엔진 | 변수 하나 줄어듦 | 기본값을 바꾸면 엔진이 의도치 않게 바뀜 | 요구사항이 `VTON_ENGINE` 명시 선택 |
| 평가 도구가 Gemini를 직접 호출 | AI 서버 재시작 없이 비교 | 키가 AI 서버 밖으로 나가고 실제 서비스 경로와 달라짐 | 키는 AI 서버에만 둔다 |
| 리포트에서 결과 이미지를 상대 경로로 링크 | HTML 파일이 작음 | 파일을 옮기면 사진이 깨짐 | 요구사항이 HTML 한 파일 |

## 결과
- AI 서버 환경변수와 재시작만으로 가상 피팅 엔진·모델을 바꿀 수 있고, 아무것도 주지 않으면 이전과 같이 IDM-VTON을 부른다.
- 같은 사진 쌍으로 엔진별 결과 사진·성공 수·처리 시간·예상 비용을 한 HTML에서 비교할 수 있다.
- 감수하는 점: `--name`과 AI 서버 실제 설정이 같은지는 사람이 맞춰야 한다. 단가는 사람이 가격표를 보고 고쳐야 하며 입력 토큰 비용은 뺐다.
  사진을 HTML에 넣어 쌍이 많으면 리포트 파일이 커진다. Gemini 경로는 고정 지시문만 써서 옷 설명을 활용하지 않는다.
- 다시 볼 조건: 엔진을 고르면 운영 설정과 기본값을 새 ADR로 정한다. Gemini 이외 엔진을 붙이면 `VTON_ENGINE` 값과 분기를 늘린다.
