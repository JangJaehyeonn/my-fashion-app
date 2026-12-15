# 0040. 앱 시작 스플래시에 androidx core-splashscreen 사용

- 상태: 채택
- 날짜: 2026-12-15
- 관련: FR-22, #174

## 배경
앱을 강제 종료한 뒤 다시 켜면 첫 화면이 뜨기 전까지 흰 창이 잠깐 보였다. 시작 테마(`Theme.FashionApp`)에 창 배경·아이콘이 없고,
`AppNavigation`이 로그인 상태(DataStore 토큰)를 읽어 첫 화면을 정하기 전까지 아무것도 그리지 않기 때문이다.
minSdk가 26이라 Android 12(API 31)의 시스템 SplashScreen API만으로는 12 미만 기기를 덮지 못한다.

## 결정
`androidx.core:core-splashscreen`(1.0.1)을 추가한다. `MainActivity`에 시작 테마 `Theme.FashionApp.Starting`
(배경 = `WearonColors.Ivory`와 같은 `@color/splash_background`, 아이콘 = 적응형 아이콘 전경 `ic_launcher_foreground`)을 걸고,
`installSplashScreen()` 후 `setKeepOnScreenCondition`으로 `MainViewModel.startReady`(로그인 상태 확인 완료)까지 스플래시를 유지한다.
유지 판단은 시계를 주입받는 `SplashKeepCondition`이 하며, 준비되지 않아도 2초가 지나면 푼다.

## 검토한 대안
| 대안 | 장점 | 단점 | 버린 이유 |
| --- | --- | --- | --- |
| 시작 테마에 `windowBackground`만 지정 | 의존성 없음 | 첫 화면 결정까지 유지할 수 없고 Android 12+ 시스템 스플래시와 모양이 달라짐 | 요구사항(유지 조건·아이콘) 미충족 |
| 별도 Compose 스플래시 화면(Route) | 자유로운 연출 | 시스템 스플래시 뒤에 화면이 하나 더 생겨 시작이 느려지고 화면 구성이 바뀜 | 화면 구성을 바꾸지 않는다는 요구사항 위반 |
| 플랫폼 SplashScreen API(API 31+)만 사용 | 의존성 없음 | Android 8~11에서는 여전히 흰 창 | minSdk 26 지원 불가 |

## 결과
- 모든 지원 버전에서 흰 창 대신 앱 바탕색과 W 아이콘이 보이고, 첫 화면이 정해지면 바로 넘어간다.
- 토큰 읽기가 늦어져도 2초 상한이 있어 스플래시에 갇히지 않는다(이후에는 기존처럼 첫 화면 결정을 기다린다).
- 스플래시 아이콘은 런처 아이콘 전경을 그대로 쓰므로 런처 아이콘을 바꾸면 함께 바뀐다. 애니메이션 아이콘이 필요해지면 다시 본다.
