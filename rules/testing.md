# 테스트

| 층 | 어디 | 무엇으로 |
|---|---|---|
| 단위 | 각 모듈 `src/test/` | kotest + mockk. 도메인 규칙과 Service의 분기 |
| 통합(IT) | `system-test/.../<서비스>/application/` · `infra/` | `AbstractIntegrationTest`(세 서비스 + Testcontainers) |
| API | `system-test/.../<서비스>/presentation/` | `AbstractApiTest`. HTTP 상태·응답 계약 |
| 인수 | `system-test/.../<서비스>/acceptance/` | 흐름 단계(`support/acceptance/`) |
| 경계 규칙 | `system-test/.../system/support/` | `LayerRuleTest` 등. 허용 목록은 `src/test/resources/boundary/`, 줄이기만 합니다 |
| E2E | `system-test/.../e2e/` | `./gradlew e2eTest`. 서버 넷을 띄워 HTTP로만 |

- 테스트 이름은 한국어 문장입니다. 주석을 쓰지 않습니다.
- 동시성 결함은 고치기 전에 실패하는 테스트로 먼저 재현합니다.
- 시간은 `TestClock`으로 움직입니다. `Thread.sleep`으로 기다리지 않고 `eventually`를 씁니다.
- 컨텍스트 애노테이션과 `@DynamicPropertySource`는 기반 클래스에만 둡니다(컨텍스트 캐시가 갈라지지 않게).
