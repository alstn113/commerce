새 코드는 아래 규칙을 기준으로 쓰고, 커밋 전에 `./gradlew spotlessCheck detekt test e2eTest`가 통과해야 합니다.

# commerce 작업 규칙

장바구니에서 쿠폰 결제·취소까지 다루는 주문·쿠폰·알림 서비스, 가입·로그인으로 JWT를 발급하는 사용자 서비스, 상품 검색·인기 순위를 읽기 전용으로 내는 catalog 서비스입니다. 결제에는 토스페이먼츠 승인 API 모양의 가짜 PG를 사용합니다. MySQL·Kafka·Redis·OpenSearch를 쓰는 Kotlin Gradle 멀티 모듈이고 버전은 `gradle/libs.versions.toml`에 있습니다.

## 먼저 지킬 것

- **기존 코드 모양을 따라 쓰지 않습니다.** 아직 고치지 않은 위반이 남아 있을 수 있으니 새 코드는 규칙 문서를 기준으로 씁니다.
- 이름은 줄이지 않고, 함수는 `{ return }` 블록 본문으로 쓰고, 주석을 달지 않고, 파일에는 최상위 타입을 하나만 둡니다([코드 작성](.harness/rules/code-style.md)).
- Controller는 `Request`·`Params`를 `Command`·`Query`로 만들어 Service에 넘깁니다([DTO·폴더 배치](.harness/rules/dto.md)).

## 작업별 규칙

검사 방법에 도구·테스트 이름(Spotless·ktlint·`CodeRuleTest` 등)이 있으면 어기는 순간 실패로 드러나고, 「리뷰」로만 적힌 규칙은 작성할 때 직접 지키고 리뷰에서 확인합니다. 경로 글롭(`paths`)이 붙은 규칙 파일(메시징·빌드·인증·체크리스트)은 그 경로의 파일을 열 때만 자동으로 불러오니, 표의 해당 규칙은 그 영역을 바꾸기 **전에 직접 읽습니다**.

| 규칙 | 언제 읽나 | 검사 방법 |
|---|---|---|
| [아키텍처](.harness/rules/architecture.md) | 서비스·모듈 의존, 포트, 트랜잭션, 잠금, 영속성, 외부 호출 장애 처리를 바꿀 때 | Gradle 컴파일, `LayerRuleTest`, `ArchitectureTest`, 실DB 통합 테스트, 리뷰 |
| [메시징·전송 계약](.harness/rules/architecture-messaging.md) | Kafka·outbox(서비스가 outbox에 기록하는 변경 포함)·릴레이·쿠폰 명령·메시지 계약, catalog의 색인·랭킹·검색 폴백을 바꿀 때 | 소비자·릴레이·계약 통합 테스트, 리뷰 |
| [빌드 type](.harness/rules/architecture-build.md) | 새 모듈을 만들거나 `gradle.properties`·의존성 버전을 바꿀 때 | Gradle 빌드, `CodeRuleTest`(좌표 문자열) |
| [인증·gateway·서버 분리](.harness/rules/architecture-edge.md) | 인증·JWT·`@CurrentUserId`·보안 설정·gateway·`/internal`·catalog 공개 경로·api/worker 역할·서비스 설정 파일을 바꿀 때 | API·E2E 테스트, 설정 리뷰 |
| [코드 작성](.harness/rules/code-style.md) | Kotlin 코드의 본문·파일·이름·주석을 다루거나 ID·상수를 만들 때 | Spotless·ktlint, detekt, `CodeRuleTest`, `ArchitectureTest`(설정 접미사·주입·불변), 리뷰 |
| [DTO·폴더 배치](.harness/rules/dto.md) | 타입이나 패키지를 배치하거나 HTTP·메시지 계약을 바꿀 때 | `ArchitectureTest`·`LayerRuleTest`(배치), `CodeRuleTest`(접미어), API·계약 테스트, 리뷰 |
| [예외와 오류 응답](.harness/rules/exception.md) | 입력 검증, 예외 번역, 오류 응답 또는 로그를 바꿀 때 | 예외 매핑·API·어댑터 테스트, 리뷰 |
| [테스트](.harness/rules/testing.md) | 테스트·fixture를 작성하거나 시간·공유 상태를 다룰 때 | 각 테스트 실행, `ArchitectureTest`(시계·대기), 공유 상태와 실행 조건 리뷰 |
| [설계 리뷰 체크리스트](.harness/rules/review-checklist.md) | 새 모델·유스케이스·포트를 설계하거나 변경을 리뷰할 때 | 리뷰(도구가 막는 줄은 표에 표시) |

## 명령어

```bash
./gradlew spotlessApply
./gradlew spotlessCheck detekt test e2eTest
./gradlew :order:core:test
```

JDK 25 툴체인을 사용하고, 통합·E2E 테스트에는 Docker가 필요합니다. 커밋 전에 두 번째 명령을 실행하고 완료 보고에 실행한 명령과 결과를 적습니다. `test`·`e2eTest`는 detekt를 부르지 않으니 `detekt`를 빼지 않습니다.

## 알려진 함정 (고치면 지웁니다)

- 쿠폰 API에는 `@Valid`와 Bean Validation이 없고, 쿠폰 Advice가 `IllegalArgumentException`을 400으로 바꿉니다. 이 경계를 바꿀 때 [예외 규칙](.harness/rules/exception.md)을 적용합니다.
- PG 취소 어댑터는 일부 `TossPaymentsApiException`을 번역 없이 던집니다. 이 경로를 바꿀 때 [예외 규칙](.harness/rules/exception.md)의 외부 연동 번역을 적용합니다.

## 변경 범위

- 규칙은 `AGENTS.md`와 `.harness/rules/`에서 고칩니다. `CLAUDE.md`·`.claude/rules`·`.agents/rules`는 이를 가리키는 링크입니다.
- `git push`, 원격 브랜치 생성, PR 생성은 사용자가 직접 요청할 때만 합니다.
- 적용된 Flyway 마이그레이션(`V*.sql`)은 유지하고, 스키마 변경은 새 번호로 추가합니다.
- 사람에게 전달하는 문서·커밋 메시지·오류 메시지는 한국어 존댓말로 씁니다.
