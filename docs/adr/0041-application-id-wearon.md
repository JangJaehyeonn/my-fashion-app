# 0041. 앱 ID(applicationId)를 com.wearon.app으로 바꾸고 소스 패키지는 유지

- 상태: 채택
- 날짜: 2026-12-15
- 관련: FR-39, #176

## 배경
`applicationId = "com.fashionapp"`은 너무 일반적이라 스토어에서 이미 쓰고 있을 수 있고, 한 번 올리면 바꿀 수 없다 (`docs/AUDIT.md` M-10).
소스 패키지(`com.fashionapp...`)와 `namespace`까지 바꾸면 거의 모든 파일이 움직여 출시 직전에 위험이 크다.

## 결정
`applicationId`만 `com.wearon.app`으로 바꾸고 `namespace`와 소스 패키지는 `com.fashionapp`으로 둔다.
패키지 이름이 필요한 곳은 하드코딩하지 않는다: 매니페스트는 `${applicationId}`, 코드는 `context.packageName`을 쓴다.
로그인 콜백 딥링크 스킴(`fashionapp://`)은 서버와 맞물려 있어 그대로 둔다.

## 검토한 대안
| 대안 | 장점 | 단점 | 버린 이유 |
| --- | --- | --- | --- |
| 소스 패키지·namespace까지 `com.wearon.app`으로 이동 | 이름이 한 가지로 통일됨 | 전 파일 이동, 리뷰·충돌 비용 큼 | 출시 직전 대규모 이동 위험 |
| `com.fashionapp` 유지 | 변경 없음 | 출시 후 바꿀 수 없고 충돌 가능성 | 감사 항목 M-10 미해결 |

## 결과
- 스토어 ID가 서비스 이름과 맞는다. `R`·`BuildConfig` 클래스는 여전히 `com.fashionapp` 패키지에 있다.
- `adb`로 액티비티를 띄울 때는 `com.wearon.app/com.fashionapp.MainActivity`처럼 두 이름을 함께 쓴다 (`docs/LOCAL_DEV.md`).
- 같은 기기에 옛 앱(`com.fashionapp`)과 새 앱이 따로 설치될 수 있으니 옛 앱은 직접 지운다.
- 카카오·구글 개발자 콘솔에 앱 패키지 이름을 등록해 둔 경우 새 이름을 추가해야 한다.
