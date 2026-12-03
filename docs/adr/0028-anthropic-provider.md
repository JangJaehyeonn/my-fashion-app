# 0028. AI 서버 Claude 모델 연결 (모델 이름으로 공급자 분기)

- 상태: 채택
- 날짜: 2026-12-03
- 관련: FR-35, #92 (FR-34 작업별 모델 환경변수 ADR 0027의 후속)

## 배경
FR-34로 작업별 모델(`AI_MODEL_CLASSIFY`·`SELECT`·`REASON`·`DIAGNOSIS`)을 환경변수로 바꿀 수 있게 됐지만, 호출 코드는 OpenAI 전용이었다.
분류·문장 작성 품질과 비용을 비교하려면 Claude 모델도 같은 자리에 넣어 볼 수 있어야 한다.
제약: 작업 코드(프롬프트·JSON 파싱·검증)는 그대로 둔다, 기본 동작은 바뀌지 않는다, 임베딩은 OpenAI 그대로,
Claude를 쓰지 않으면 Anthropic 키 없이 기동, 실패하면 백엔드의 기존 대체 동작(미분류 저장, 규칙 기반 문장)이 그대로 일어나야 한다.

## 결정
- 공급자는 모델 이름으로 정한다: `claude-`로 시작하면 Anthropic Messages API, 그 밖에는 OpenAI. 별도 `AI_PROVIDER_*` 변수는 두지 않는다.
- 호출은 `app/services/llm.py`의 `complete()` 하나로 모은다. 입력은 사용자 문장, 선택 시스템 문장, 선택 이미지 바이트·MIME, 최대 출력 토큰,
  출력은 응답 문자열이다. 작업 코드는 공급자를 모르고 문자열을 받아 기존 파싱·검증을 그대로 한다.
  - OpenAI 전용 옵션(temperature, `response_format=json_object`, 이미지 `detail`)은 OpenAI 경로에서만 쓰고 Anthropic 경로에서는 무시한다.
    고정한 anthropic SDK 2.16.0의 `messages.create`에는 temperature 인자가 없다.
  - 이미지는 Anthropic에 `{"type": "image", "source": {"type": "base64", "media_type", "data"}}` 블록으로 보낸다.
  - 빈 응답은 두 공급자 모두 `ValueError`로 올린다 (이전 분류·진단 코드와 같은 처리).
- Anthropic 오류(타임아웃·4xx·5xx·한도 소진)는 감싸지 않고 그대로 올린다. OpenAI 오류도 감싸지 않고 올라가므로 FastAPI가 같은 500 응답을 내고,
  파싱 실패는 공통 파싱 코드를 지나므로 이유 문장은 502, 나머지는 500으로 OpenAI와 똑같다. 백엔드는 2xx가 아니면 기존 대체 동작을 한다.
- Anthropic 클라이언트는 처음 Claude 모델을 호출할 때만 만든다. `ANTHROPIC_API_KEY`는 선택값이고,
  `Settings` 검증에서 Claude 모델을 설정한 `AI_MODEL_*`가 있는데 키가 없거나 비어 있으면 빠진 변수 이름을 한국어로 알리며 기동을 멈춘다.
- OpenAI 클라이언트는 `llm.openai_client` 하나로 합치고, 임베딩(`/ai/embed`)은 이 클라이언트로 계속 `text-embedding-3-small`을 부른다.
- 의존성: 공식 `anthropic` 파이썬 SDK를 `anthropic==2.16.0`으로 고정한다. 인증 헤더·재시도·오류 타입을 직접 구현하지 않기 위해서이고,
  버전을 고정해 SDK 변경으로 요청 형식이 조용히 바뀌지 않게 한다.

## 검토한 대안
| 대안 | 장점 | 단점 | 버린 이유 |
| --- | --- | --- | --- |
| 작업별 `AI_PROVIDER_*` 변수 추가 | 이름 규칙에 기대지 않음 | 변수가 두 배, 모델과 공급자가 어긋나는 설정 가능 | 요구사항이 모델 이름 접두어 분기 |
| httpx로 Messages API 직접 호출 | 의존성 추가 없음 | 헤더·버전·재시도·오류 구분을 직접 유지 | 공식 SDK가 더 안전하고 짧음 |
| OpenAI 호환 엔드포인트로 Claude 호출 | OpenAI 코드 재사용 | 이미지·옵션 호환 범위가 제한적, 공식 경로 아님 | 요구사항이 Messages API |
| Anthropic 오류를 별도 HTTP 응답(예: 503)으로 변환 | 원인 구분이 쉬움 | OpenAI 실패와 응답이 달라짐 | 요구사항이 'OpenAI 실패와 같은 오류' |
| 기동 시 Anthropic 클라이언트를 미리 생성 | 첫 호출 지연 없음 | Claude를 안 써도 객체가 생김 | 인수 기준이 'Claude 모델이 없으면 만들지 않음' |

## 결과
- `AI_MODEL_*`에 `claude-` 모델을 넣고 `ANTHROPIC_API_KEY`를 주면 AI 서버 재시작만으로 해당 작업이 Claude로 바뀐다. 아무것도 주지 않으면 이전과 같다.
- 감수하는 점: Claude 경로에서는 temperature와 JSON 모드를 쓰지 못해 프롬프트의 'JSON만 출력' 지시와 기존 파싱(코드 블록 제거)에 의존한다.
  `claude-`로 시작하지 않는 Anthropic 모델 이름은 OpenAI로 간다.
- 다시 볼 조건: 다른 공급자를 더 붙이거나, Claude 경로에서 구조화 출력이 필요해지면 `complete()` 인자와 분기 규칙을 새 ADR로 정한다.

## 추가 결정 (2026-12-03): Claude thinking 끄기

현재 Claude 모델은 `thinking`을 보내지 않으면 기본으로 먼저 생각(adaptive thinking)하고, 생각 토큰도 `max_tokens`에 포함된다.
옷 분류(300토큰)처럼 짧은 작업에서 생각만 하다 한도를 다 써서 빈 응답(stop_reason=max_tokens)이 나오는 것을 실제 실행에서 확인했다.
이 서버의 작업은 후보 선택과 문장 작성뿐이라 깊은 추론이 필요 없으므로 생각을 끈다.
Haiku는 `{"type": "disabled"}`, Sonnet은 `disabled`를 받지 않아 `{"type": "between_tools"}`를 보낸다.
그 밖의 Claude 모델은 기본 동작을 두고 `max_tokens`에 4096을 더해 답이 들어갈 자리를 남긴다.
