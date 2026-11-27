# commerce — 에이전트 작업 규칙

장바구니에서 쿠폰 결제·취소까지 도는 작은 커머스입니다. 주문·쿠폰·알림 세 서비스이고, 결제는 토스페이먼츠 승인 API 모양의 가짜 PG입니다.
Kotlin 2.3 + Java 25 + Spring Boot 4.1 + MySQL 8.4 + Kafka + Redis 7.4이고, Gradle 멀티 모듈입니다.

이 파일이 원본입니다. `CLAUDE.md`는 이 파일을 가리키는 심링크이고, `.claude/rules`와 `.agents/rules`는 [`.harness/rules/`](.harness/rules/)를 가리키는 심링크입니다. 규칙을 고칠 때는 이 파일과 `.harness/`만 고칩니다.

## 규칙은 `.harness/rules/`에 있습니다

| rule | 언제 읽나 |
|---|---|
| [`architecture`](.harness/rules/architecture.md) | 새 코드를 어느 모듈·패키지에 둘지, 무엇을 import 할 수 있는지 |
| [`code-style`](.harness/rules/code-style.md) | Kotlin 코드를 쓸 때. 한 파일 한 타입, 주석 금지, 줄여 쓰지 않기, 블록 펼치기, OOP |
| [`dto`](.harness/rules/dto.md) | 요청·응답·명령·결과·메시지 타입을 만들 때. 위치와 이름 |
| [`exception`](.harness/rules/exception.md) | 실패를 던지거나 오류 응답을 만들 때 |
| [`testing`](.harness/rules/testing.md) | 테스트를 쓸 때 |

## 명령어

```bash
./gradlew spotlessApply                 # ktlint 포맷
./gradlew spotlessCheck test e2eTest    # 커밋 전. Docker가 켜져 있어야 합니다
./gradlew :order:core:test              # 모듈 하나만
```

JDK 25 툴체인을 씁니다. Testcontainers가 MySQL 8.4, Kafka, Redis 7.4를 띄웁니다.

## 하지 말 것

- `git push`, 원격 브랜치 생성, PR 생성은 사용자가 직접 요청할 때만 합니다.
- 적용된 Flyway 마이그레이션(`V*.sql`)은 고치지 않습니다. 바꿀 것이 있으면 새 번호로 추가합니다.
- 서비스끼리 서로의 모듈을 의존하지 않습니다. HTTP와 Kafka로만 이야기합니다.

## 한국어

사람에게 말을 거는 표면(커밋, 문서, 오류 메시지가 아닌 로그 문구 제외)은 존댓말입니다. 코드에는 주석을 쓰지 않습니다([`code-style`](.harness/rules/code-style.md)).
