# Phase 4 인수 테스트 초안 메모

대상: FR-23, FR-24 (17건). 같은 Phase의 앱 화면 요구사항(`verify = "human"`)은 사람이 확인하므로 테스트를 만들지 않았다.

## 옮길 때
- `acceptance_draft/phase4/test_fr23.py`, `test_fr24.py`, 빈 `__init__.py` → `acceptance/phase4/`.
  두 파일은 저장소 루트를 `Path(__file__).parents[2]`로 찾으므로 `acceptance/phase4/`로 옮겨도 그대로 맞다.
- **가짜 AI 서버는 바꾸지 않았다.** FR-23은 엔드포인트를 지우는 일이고 FR-24는 스택 없이 도는 오프라인 도구라 새 AI 엔드포인트가 필요 없다.
  그래서 `acceptance_draft/fake_ai/`와 `acceptance_draft/test_fake_ai_phase4.py`는 만들지 않았다.
  하네스의 `POST /ai/shopping/recommend`(가짜)는 남겨 둔다. 기존 엔드포인트를 지우지 말라는 규칙 때문이고, 백엔드가 더 이상 부르지 않으니 해가 없다.
  하네스를 정리하고 싶으면 사람이 따로 지운다.
- 확인한 것: `python3 -m pytest --collect-only -q -p acceptance.conftest acceptance_draft/phase4`에서 17건이 수집되고 표시 검사(`fr` 마커)를 통과함.
  스택 테스트는 구현이 없어 돌리지 않았다. 스택이 필요 없는 테스트(FR-23 저장소 검사, FR-24 전부)도 이 환경에서는 명령 승인이 나지 않아 실행하지 못했다.

## FR-23 쇼핑 도우미 제거
- `POST /api/shopping/recommend`는 인증된 사용자에게 404 (본문 있음·없음 둘 다). 백엔드가 `/ai/shopping/recommend`를 부르지 않는다.
- '진단 기능은 건드리지 않는다' → `GET /api/diagnosis`가 200, 빈 목록.
  '다른 API 인수 테스트가 모두 통과한다'는 CI가 끝난 요구사항의 인수 테스트를 함께 돌려 확인한다. 여기서는 옷 등록·목록만 간단히 다시 본다.
- '저장소에서 참조가 남지 않는다'는 텍스트 검사다. 표식: `shopping/recommend`, `shopping_recommend`(k6 지표 `latency_ai_shopping_recommend`),
  `ShoppingRecommend`(백엔드·앱·AI 서버 요청·응답 클래스), `recommendShopping`(`AiServerClient`), `ShoppingApi`(앱 Retrofit).
  그리고 쇼핑 도우미 파일(백엔드 `domain/shopping/Shopping{Controller,Service,RecommendRequest}.java`, `ai-server/app/routers/shopping.py`,
  앱 `data/api/ShoppingApi.kt`, `data/repository/ShoppingRepository.kt`)이 없어야 한다. k6(`performance/*.js`)는 따로 한 번 더 본다.
- 검사에서 뺀 곳: `.git`, 빌드 산출물, `acceptance/`, `acceptance_draft/`, `docs/requirements/`, `docs/adr/`(제거 ADR이 옛 경로를 말할 수 있음),
  `docs/devlog.md`(읽기 전용 기록), `docs/AUDIT.md`(특정 시점의 감사 기록). AUDIT.md도 고쳐야 한다고 보면 `EXCLUDED_PATHS`에서 빼면 된다.
- **요구사항과 지금 코드가 다른 점 (사람 확인 권장)**: detail은 "앱 ui/shopping을 지운다"고 하지만, 지금 `ui/shopping/ShoppingScreen`·`ShoppingViewModel`은
  하단 '쇼핑' 탭의 쇼핑 홈(살까 말까 비교, 최근 확인 기록)이다 (`Navigation.kt`의 `Route.SHOPPING`). 쇼핑 도우미 화면은 이미 이 화면으로 바뀌었다고 보고,
  그 두 파일은 지우라고 요구하지 않았다. 앱 쪽 쇼핑 도우미 흔적은 `ShoppingApi`·`ShoppingRepository`·`ShoppingRecommend*` 모델이다.
- `HomeService`/`HomeSummaryResponse`도 `recommendShopping`·`AiShoppingRecommendResponse`를 쓴다. 표식 검사에 걸리므로 구현에서 함께 정리해야 한다
  (홈 요약의 `shoppingRecommendation` 필드도 쇼핑 도우미 API 참조로 본다).
- AI 서버 `recommend_service.py`의 `shopping_suggestions`(상황 추천의 검색 제안)는 쇼핑 도우미가 아니므로 표식에 넣지 않았다.
  쇼핑몰 검색어 생성 프롬프트 모듈(FR-25 재사용)의 이름도 검사하지 않는다.

## FR-24 평가 도구
요구사항에 실행 방법·리포트 형식이 없어 아래 계약을 가정했다. 구현이 다르게 정하면 이 부분만 맞추면 된다.
- 실행: 저장소 루트에서 `python3 evals/similarity/run.py --out <경로>`, `python3 evals/combos/run.py --out <경로>`.
  다른 인자 없이 돌리면 저장소에 둔 샘플 정답 쌍 파일·샘플 조합 파일과 저장된 벡터 캐시를 쓴다 (CI의 '캐시 기반 작은 샘플'). 성공 시 종료 코드 0.
- 리포트는 텍스트 한 파일(마크다운 표 권장). 요구사항 낱말을 그대로 담는지 본다:
  similarity = 기준값 `0.70`~`0.95`(0.05 간격) 각각, `precision`, `recall`, `precision@3`(대소문자 무시), `오판`.
  combos = `일치율`, `불일치`.
  정확한 수치는 샘플 파일을 구현이 만들기 때문에 단정하지 않았다. 대신 같은 입력을 두 번 돌리면 리포트가 같아야 한다(규칙 계산이므로).
  리포트에 실행 시각을 넣으면 이 검사가 깨진다 — 시각을 넣으려면 주입받게 하거나 빼야 한다.
- '--live 없이 외부 API를 호출하지 않는다': `OPENAI_API_KEY`·`OPENAI_BASE_URL`을 지우고, `socket.connect`·`getaddrinfo`를 막아 기록하는
  `sitecustomize.py`를 `PYTHONPATH` 맨 앞에 둔 채 돌린다. 기록이 하나라도 있으면 실패다. combos도 같은 조건으로 확인한다.
  Python 밖(예: gradle로 Java 엔진 실행)의 네트워크는 이 방법으로 막히지 않는다.
- combos가 FR-09 규칙 엔진(백엔드 Java)을 어떻게 쓰는지는 정하지 않았다. 규칙 파일을 같이 읽는 방식이든 다른 방식이든
  위 명령 하나로, 네트워크 없이, 300초 안에 끝나야 한다.

## FR-42 옷 등록 보상 (2026-12-11 추가)
- 살까 말까 문턱을 '옷장 5벌 미만'에서 '옷장(새 옷 제외)으로 코디를 1개도 못 만듦'으로 바꾼다. 그래서 FR-11의 `test_closet_of_four_is_too_small`
  (상의1·하의2·신발1 = 코디 1개라 새 문턱에서는 통과)를 지우고, `test_fr42.py`의 `test_closet_without_combo_is_too_small`·`test_three_piece_closet_can_check`로 옮겼다.
- `POST /api/clothes` 응답에 comboCountBefore/comboCountAfter, `GET /api/clothes/next-best`(가상 옷 1벌의 최대 +N).
  가상 옷은 색 등 속성이 없는 ComboItem이라 ComboRules에서 모든 옷과 어울린다(색 null은 어울림). 그래서 값은 '최대'다.
- 주간 지표(FR-14)의 '5벌' 단계 이름은 그대로 둔다(지표 정의는 이 요구사항 범위 밖).

## FR-43 코디 공유 카드 (2026-12-11 추가)
- 카드 이미지는 앱에서 만든다. 백엔드는 `GET /api/wears/week?date=`(그 주 월~일 착용 기록, 날짜별 옷, 서로 다른 옷 수, 기록한 날 수)만 더한다.
- 기존 착용 기록 테이블(wear_records: user_id, clothes_id, worn_on)로 계산하므로 새 테이블이 없다.

## FR-44 옷 사진 다듬기 (2026-12-11 추가)
- 사진 다듬기(배경 투명·자르기·보정)는 앱에서 한다. 백엔드는 `PUT /api/clothes/{id}/image`로 사진만 바꾸는 API를 더한다.
- `fixtures/tiny_transparent.png`(4x4 완전 투명 PNG)는 다듬은 사진 대신 올리는 샘플이다. 가짜 AI 서버는 바꾸지 않는다(다시 분류하지 않으므로 호출이 없다).

## FR-45 코디 통째로 입어보기 (2026-12-13 추가)
- 기존 `POST /api/vton`에 `clothesIds`(폼 필드 반복, 1~4개)를 더하는 방식이라 새 엔드포인트가 없다. garmentImage는 앱이 만든 코디 그림.
- 가짜 AI 서버 `/ai/vton`은 폼을 읽지 않고 작은 PNG를 돌려주므로 mode 필드가 더해져도 바꾸지 않는다.
- 주간 한도 카운터를 못 쓰는 환경(remainingThisWeek = null)에서는 횟수 감소 확인을 건너뛴다(FR-37 가정과 같음).

## FR-46 내 아바타 만들기 (2026-12-14 추가)
- 체형 규칙(BMI 경계 18.5·23·25·30, 앞말 '어깨 넓은/좁은' → '배가 조금 나온/납작한' 순서)은 백엔드가 정한다. 테스트는 183cm·80kg(BMI 23.9, AVERAGE)과 170cm·60kg(BMI 20.8, LEAN)으로 본다.
- 가짜 AI 서버에 `/ai/avatar`(JSON, count 1~4 → imagesBase64 count장)를 더했다. 같은 작은 PNG를 count번 돌려준다.
- 주간 한도(기본 3)는 remainingThisWeek가 null이면 확인하지 않는다(FR-37 가정과 같음).

## FR-47 아바타로 입어보기 (2026-12-14 추가)
- 기존 `POST /api/vton`에 `useAvatar=true`를 더하는 방식이다. personImage를 보내지 않는다. garmentImage는 앱이 만든 코디 그림.
- 재사용 키는 아바타·정렬한 clothesIds·옷 imageUrl·엔진·모델이라, 옷 순서를 바꿔 보내도 재사용된다(테스트가 순서를 뒤집어 보낸다).
- 가짜 AI 서버 `/ai/vton`은 폼을 읽지 않으므로 personKind 필드가 더해져도 바꾸지 않는다. 호출 수는 `/__calls`로 센다.

## FR-49 살까 말까 옷 섞어 입혀보기 (2026-12-14 추가)
- 후보 옷은 `POST /api/vton`의 `extraGarment`(파일)·`extraCategory`로 보낸다. 옷장에 저장하지 않는다(테스트가 옷장 개수로 확인).
- 재사용 키에 후보 사진 바이트 해시가 들어가므로, 다른 후보 사진은 `fixtures/tiny_transparent.png`로 바꿔 보낸다.
- 아바타 모드로만 확인한다. 내 사진 모드도 같은 필드를 받지만 사진·횟수 규칙은 FR-45·47 테스트가 이미 본다.
