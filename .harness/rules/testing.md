업무 규칙은 단위 테스트로 확인하고, 잠금·커밋·전달 계약은 실제 인프라에서 검증합니다.

# 테스트

| 층 | 위치와 도구 | 검사 방법 |
|---|---|---|
| 단위 | 각 모듈의 `src/test/`, Kotest·MockK | 도메인 규칙과 유스케이스 분기를 실행합니다. |
| 통합 | `system-test/src/test/kotlin/com/daon/commerce/<서비스>/application/`·`infra/`, `AbstractIntegrationTest`, Testcontainers | DB 전이, 트랜잭션, 외부 연동과 장애 후 복구를 확인합니다. |
| API | `system-test/src/test/kotlin/com/daon/commerce/<서비스>/presentation/`, `AbstractApiTest` | HTTP 상태, 공개 오류 코드, 응답 JSON을 대조합니다. |
| 인수 | `system-test/src/test/kotlin/com/daon/commerce/<서비스>/acceptance/`, `system/support/acceptance/`의 공용 단계 | 사용자 흐름을 여러 단계에 걸쳐 확인합니다. |
| 경계 규칙 | `system-test/src/test/kotlin/com/daon/commerce/system/support/`, `src/test/resources/boundary/` | `LayerRuleTest`(import 허용 목록 `layer-allowlist.txt`)와 `ArchitectureTest`(ArchUnit, 동결 저장소 `archunit-store`)가 계층·서비스 경계·배치를, `CodeRuleTest`가 소스 모양을 확인합니다. ArchUnit이 읽는 것은 order·coupon·notification·user·catalog의 main 클래스와 `system-test`의 테스트 클래스뿐입니다. gateway와 각 모듈 `src/test`의 단위 테스트는 읽지 않고, 새 서비스는 `ArchitectureTest`·`LayerRuleTest`의 서비스 목록에 넣어야 검사됩니다. 동결 저장소는 `archunit.properties`의 `allowStoreCreation=false`·`allowStoreUpdate=false`라 자동으로 바뀌지 않습니다. 새 위반은 실패하고, 이미 있던 위반을 고쳐도 저장소에 남은 줄 때문에 `StoreUpdateFailedException`으로 실패하니 고친 변경에서 `archunit-store`의 해당 줄과 `layer-allowlist.txt`의 대응 줄을 같이 지웁니다. 규칙 설명을 바꿔도 같은 예외로 실패하니 `stored.rules`의 설명 줄도 고칩니다. |
| E2E | `system-test/src/test/kotlin/com/daon/commerce/e2e/`, `./gradlew e2eTest` | gateway(bootJar를 별도 프로세스로 세 대: 일반, 제한이 엄격한 앞문, Redis에 닿지 않는 앞문)와 주문 서버 두 대·쿠폰·알림·사용자 서버를 띄우고 가입 → 로그인 → 주문 → 결제 → 쿠폰 → 알림을 gateway 앞문으로 HTTP만 써서 확인합니다(가짜 PG 인증·정합성 조회 `/dev`와 SQL fixture는 직접 호출). 429, `/internal` 404, 경로 우회 400은 `GatewayEndToEndTest`가 봅니다. 서비스 간 내부 호출과 JWKS는 직접 주소입니다. |

## 시간·경합·공유 상태

| 규칙 | 검사 방법 |
|---|---|
| 저장 시각·만료·업무 판정에는 주입한 UTC `Clock`을 사용합니다. 통합 테스트는 `TestClock`으로 업무 시간을 움직입니다. Redis 만료 시각을 계산할 때도 같은 업무 시계를 씁니다. 경과 시간·시간 제한은 `System.nanoTime()` 등 단조 시계를 사용합니다. | 만료 경계 테스트, `ArchitectureTest`(main의 `now()` 직접 호출과 `@Bean` 메서드 밖의 `Clock.systemUTC()`), 리뷰 |
| 비동기 테스트는 `eventually`처럼 제한 시간과 실패 진단을 제공하는 공용 대기 함수를 씁니다. 테스트 본문에 고정 `Thread.sleep`을 두지 않습니다. 공용 폴링은 준비 상태를 조건으로 확인하고, 경과 시간 제한에는 `System.nanoTime()` 등 단조 시계를 사용합니다. | `ArchitectureTest`(`system-test` 테스트 클래스의 `Thread.sleep`은 `POLLING_HELPERS`에 적은 공용 대기 함수에서만 허용하니 새 대기 함수는 거기에 추가, 모듈 단위 테스트는 리뷰), 리뷰 |
| 동시성 결함을 고치기 전에 실패하는 테스트로 재현합니다. 배리어·래치로 실행을 맞추고 필요한 경우 DB 잠금 대기를 확인합니다. 경쟁 전이의 승자 수, 패자의 부수 효과, 롤백과 재시도 결과를 검증합니다. | 실DB 통합 테스트 |
| 모듈에서만 쓰는 fixture는 가까운 `src/test/`에 둡니다. 네 서비스의 조립과 테스트 더블은 `system-test/src/test/kotlin/com/daon/commerce/system/support/`에 둡니다. 공유 직렬화 계약 fixture는 `system-test/src/test/resources/contracts/<토픽>/v1/`처럼 토픽과 버전별로 둡니다. | 리뷰, 생산자·소비자 계약 테스트 |
| 테스트마다 공유 DB·Redis·시계·더블을 초기화합니다. 현재 `AbstractIntegrationTest`는 주문 ID 범위도 나눠 이전 사건의 늦은 소비가 섞이지 않게 합니다. 같은 상태를 공유하는 테스트는 순차 실행합니다. 병렬화하려면 DB·큐·시계·더블의 상태를 테스트마다 격리합니다. | 초기화 코드와 병렬 실행 설정 리뷰 |
| 통합·API 테스트의 토큰은 `Http.asUser(userId)`·`Http.asAdmin()`이 `TestTokens`로 user 앱의 서명 키를 써서 발급합니다(가입 없이 임의 사용자 ID, 관리자는 `TestTokens.ADMIN_USER_ID`). 클레임을 직접 정할 때는 `TestTokens.signed(claims)`를 씁니다. 테스트 앱은 `test` 프로필로 뜨고 그 값은 `system-test/src/test/resources/*-test.yml`에 둡니다. user 앱은 시스템 시계로 서명합니다. 서버들이 실제 시각으로 만료를 검사하므로 `TestClock`을 쓰지 않습니다. | 리뷰 |
| 컨텍스트 애노테이션과 `@DynamicPropertySource`는 공용 기반 클래스에 둡니다. 테스트 이름은 동작과 결과가 드러나는 한국어 문장으로 씁니다. | 리뷰 |
