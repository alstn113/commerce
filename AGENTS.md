작업에 해당하는 규칙을 먼저 읽고, 지정된 범위의 변경을 검사합니다.

# commerce 작업 규칙

장바구니에서 쿠폰 결제·취소까지 다루는 주문·쿠폰·알림 서비스와, 가입·로그인으로 JWT를 발급하는 사용자 서비스입니다. 결제에는 토스페이먼츠 승인 API 모양의 가짜 PG를 사용합니다. Kotlin 2.3, JDK 25, Spring Boot 4.1, MySQL 8.4, Kafka, Redis 7.4를 쓰는 Gradle 멀티 모듈입니다.

이 파일과 [`.harness/rules/`](.harness/rules/)가 규칙 원본입니다. `CLAUDE.md`는 이 파일을 가리킵니다. `.claude/rules`와 `.agents/rules`는 `.harness/rules/`를 가리킵니다. 규칙을 고칠 때는 원본을 수정합니다.

## 먼저 지킬 것

- **기존 코드 모양을 따라 쓰지 않습니다.** 아직 고치지 않은 위반이 남아 있을 수 있습니다. 새 코드는 아래 규칙을 기준으로 쓰고, `CodeRuleTest`·`LayerRuleTest`가 통과해야 커밋합니다.
- 이름을 줄이지 않습니다(`r`·`o`·`getOrder: GetOrderService` 금지 → `request`·`order`·`getOrderService`). 함수는 `{ return }` 블록 본문입니다. 주석을 쓰지 않습니다.
- Controller는 `Request`·`Params`를 `Command`·`Query`로 만들어 Service에 넘깁니다.

## 작업별 규칙

| 규칙 | 언제 읽나 | 검사 방법 |
|---|---|---|
| [아키텍처](.harness/rules/architecture.md) | 서비스·모듈 의존, 포트, 트랜잭션, 잠금, 영속성, 전송 흐름을 바꿀 때 | Gradle 컴파일, `LayerRuleTest`, 실DB·메시징 통합 테스트, 리뷰 |
| [코드 작성](.harness/rules/code-style.md) | Kotlin 코드의 본문·파일·이름·주석을 다루거나 ID·상수를 만들 때 | Spotless·ktlint, `CodeRuleTest`, 리뷰 |
| [DTO·폴더 배치](.harness/rules/dto.md) | 타입이나 패키지를 배치하거나 HTTP·메시지 계약을 바꿀 때 | 경계·API·계약 테스트, `CodeRuleTest`, 리뷰 |
| [예외와 오류 응답](.harness/rules/exception.md) | 입력 검증, 예외 번역, 오류 응답 또는 로그를 바꿀 때 | 예외 매핑·API·어댑터 테스트, 리뷰 |
| [테스트](.harness/rules/testing.md) | 테스트·fixture를 작성하거나 시간·공유 상태를 다룰 때 | 각 테스트 실행, 공유 상태와 실행 조건 리뷰 |

## 명령어

```bash
./gradlew spotlessApply
./gradlew spotlessCheck test e2eTest
./gradlew :order:core:test
```

JDK 25 툴체인을 사용합니다. 커밋 전 두 번째 명령을 실행합니다. 통합·E2E 테스트를 실행하려면 Docker가 필요합니다. 새 모듈은 `settings.gradle.kts`에 `include` 한 줄과 모듈 `gradle.properties`의 `type=`으로 추가하고, 의존성은 `gradle/libs.versions.toml`에 둡니다([빌드 type](.harness/rules/architecture.md#빌드-type)).

## 변경 범위

- `git push`, 원격 브랜치 생성, PR 생성은 사용자가 직접 요청할 때만 합니다.
- 적용된 Flyway 마이그레이션(`V*.sql`)은 유지하고, 스키마 변경은 새 번호로 추가합니다.
- 사람에게 전달하는 문서·커밋 메시지·오류 메시지는 한국어 존댓말로 씁니다.
