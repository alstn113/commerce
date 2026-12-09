새 코드는 아래 규칙을 기준으로 씁니다. 커밋 전에 `./gradlew spotlessCheck detekt test integrationTest e2eTest`가 통과해야 합니다.

# commerce 작업 규칙

장바구니에서 쿠폰 결제·취소까지 다루는 주문·쿠폰·알림 서비스, 가입·로그인으로 JWT를 발급하는 사용자 서비스, 상품 검색·인기 순위를 읽기 전용으로 내는 catalog 서비스, 전시 기획전을 편집하고 고객에게 내는 display 서비스, 앞단의 gateway로 이루어진 Kotlin Gradle 멀티 모듈입니다. 로컬 데모는 모의 PG와 알림톡에 연결하며, 배포 프로필의 외부 발송은 Amazon SES를 사용합니다. MySQL·Kafka·Redis·OpenSearch를 쓰고 버전은 `gradle/libs.versions.toml`에 있습니다.

## 먼저 지킬 것

- **기존 코드 모양을 따라 쓰지 않습니다.** 고치지 않은 위반이 남아 있을 수 있으니 규칙 문서를 기준으로 씁니다.
- 새 계층이나 인터페이스는 어떤 정책, 트랜잭션, 변환 또는 외부 의존성을 맡는지 확인하고 추가합니다. 판단 기준은 [아키텍처](.claude/rules/architecture.md#책임과-확장점)에 둡니다.
- 이름은 [도메인 용어와 코드 작성 규칙](.claude/rules/code-style.md)을 따르고, 함수는 `{ return }` 블록 본문으로 씁니다. 주석은 코드만으로 알기 어려운 이유를 독립된 한 줄에 적습니다. 파일에는 최상위 타입을 하나만 둡니다([코드 작성](.claude/rules/code-style.md)).
- **HTTP API와 Kafka 메시지의 원본은 `docs/contracts/`입니다.** 경로, 인증, 응답, 메시지 구조나 전달 계약을 바꾸면 영향을 받는 명세를 먼저 맞춥니다. 순서와 검증 방법은 [API·메시지 계약](.claude/rules/contracts.md)을 따릅니다.
- Controller는 `Request`·`Params`를 `Command`·`Query`로 만들어 Service에 넘깁니다([DTO·폴더 배치](.claude/rules/dto.md)).
- 나가는 쪽 인터페이스는 `application/` 바로 아래에 두고, `port` 패키지와 `XxxPort` 이름은 쓰지 않습니다. 이름은 `PaymentGateway`·`MessageSender`·`EventPublisher`처럼 역할을 말하게 짓습니다([DTO·폴더 배치](.claude/rules/dto.md)).
- Controller 본문은 `val command`(읽기는 `val query`), `val result = xxxService(command)`, `val response = XxxResponse.from(result)` 세 단계로 나눠 쓰고 한 식으로 뭉치지 않습니다. 요청 본문은 `@Valid @RequestBody` 순서입니다([코드 작성](.claude/rules/code-style.md)). 요청 처리 메서드는 모두 `ResponseEntity<T>`를 돌려주고, `ResponseEntity`는 호출마다 줄을 나눠 `return ResponseEntity`로 씁니다.
- 줄을 나누는 기준은 [줄바꿈과 서식](.claude/rules/code-style.md#줄바꿈과-서식) 표가 정하고 ktlint(`.editorconfig`)가 `spotlessCheck`로 막습니다. 고칠 때는 `./gradlew spotlessApply`를 돌립니다.

## 작업별 규칙

해당 영역을 바꾸기 전에 읽습니다. 메시징·빌드·인증·체크리스트 파일은 **직접 읽습니다**. 경로 글롭(`paths`)에 맞는 파일을 열 때만 자동으로 불러옵니다. 각 파일의 표 마지막 열에 검사 방법이 있습니다. 도구·테스트 이름이 적힌 규칙은 어기는 순간 실패하고, 「리뷰」로만 적힌 규칙은 작성할 때 직접 지킵니다.

| 규칙 | 언제 읽나 |
|---|---|
| [아키텍처](.claude/rules/architecture.md) | 서비스·모듈 의존, 나가는 인터페이스, 트랜잭션, 잠금, 영속성, 외부 호출 장애 처리를 바꿀 때 |
| [메시징·전송 계약](.claude/rules/architecture-messaging.md) | Kafka·outbox(서비스가 outbox에 기록하는 변경 포함)·릴레이·쿠폰 명령·메시지 계약, catalog의 색인·랭킹·검색 폴백을 바꿀 때 |
| [빌드 구성](.claude/rules/architecture-build.md) | 새 모듈을 만들거나 `build-logic/`·모듈 `build.gradle.kts`·의존성 버전을 바꿀 때 |
| [인증·gateway·서버 분리](.claude/rules/architecture-edge.md) | 인증·JWT·`@CurrentUserId`·보안 설정·gateway·`/internal`·catalog 공개 경로·api/worker 역할·서비스 설정 파일을 바꿀 때 |
| [코드 작성](.claude/rules/code-style.md) | Kotlin 코드의 본문·파일·이름·주석·줄바꿈을 다루거나 ID·상수를 만들 때 |
| [API·메시지 계약](.claude/rules/contracts.md) | HTTP 경로·상태·본문·오류 코드나 Kafka 토픽·메시지를 바꿀 때(`docs/contracts/`가 원본) |
| [DTO·폴더 배치](.claude/rules/dto.md) | 타입이나 패키지를 배치하거나 HTTP·메시지 계약을 바꿀 때 |
| [예외와 오류 응답](.claude/rules/exception.md) | 입력 검증, 예외 번역, 오류 응답 또는 로그를 바꿀 때 |
| [테스트](.claude/rules/testing.md) | 테스트·fixture를 작성하거나 시간·공유 상태를 다룰 때 |
| [설계 리뷰 체크리스트](.claude/rules/review-checklist.md) | 새 모델·유스케이스·인터페이스를 설계하거나 변경을 리뷰할 때 |

## 구현과 문서 맞추기

- 동작을 바꾸기 전에 외부 계약과 기존 테스트를 확인합니다. 새 동작은 계약을 먼저 정의하고 구현과 테스트를 맞춥니다. 기존 계약과 코드가 어긋난 경우에는 의도한 동작을 확인한 뒤 틀린 쪽을 고칩니다. 내부 리팩터링은 기존 공개 계약을 보존하고 관련 테스트로 확인합니다.
- 변경한 동작이 이미 문서에 있으면 같은 작업에서 수정합니다. 실행 명령과 설정값은 로컬 실행 안내나 관련 운영 문서, 서비스 경계와 호출 순서는 아키텍처 문서, 선택의 근거는 해당 ADR을 확인합니다. 재시도 주기, 만료, 작업 임대 같은 값은 최신 설정과 대조하고 문서마다 반복해서 적기보다 정본을 연결합니다.
- 학습용 원고와 사이트는 형제 저장소 `../site`에 있습니다. 구현이 바뀌어 기존 설명이 틀렸을 때 관련 문서를 찾아 함께 맞춥니다. 로컬에서 검증한 동작, 부하 가정, AWS 배포 설계안은 문서에서 범위를 밝힙니다.

## 명령어

```bash
./gradlew spotlessApply
./gradlew spotlessCheck detekt test integrationTest e2eTest
./gradlew :services:order:core:test
```

JDK 25 툴체인을 쓰고, 통합·E2E 테스트에는 Docker가 필요합니다. `test`·`e2eTest`는 detekt를 부르지 않으니 `detekt`를 빼지 않습니다. 완료 보고에 실행한 명령과 결과를 적습니다.

## 변경 범위

- 규칙은 `AGENTS.md`와 `.claude/rules/`에서 고칩니다. `CLAUDE.md`는 `@AGENTS.md`로 이 파일을 가져오고, Claude는 `.claude/rules/`를 자동으로 읽습니다. 다른 에이전트는 위 표의 링크를 따라 읽습니다.
- `git push`, 원격 브랜치 생성, PR 생성, 배포는 사용자가 각 작업을 직접 요청할 때만 합니다. 요청한 변경만 포함되도록 스테이징과 원격에 올라갈 커밋을 각각 확인합니다. 이전 작업의 푸시 승인을 다른 변경에 이어 쓰지 않습니다.
- API 명세 Pages는 `workflow_dispatch`로 수동 배포합니다. 푸시 트리거를 추가하지 않습니다. 배포를 요청받으면 실행이 끝난 뒤 공개 README 링크에서 OpenAPI와 AsyncAPI가 열리고 참조 스키마가 로드되는지 확인합니다.
- 사람에게 전달하는 문서·커밋 메시지·오류 메시지는 한국어 존댓말로 씁니다.

## 커밋

- 제목은 `타입(범위): 무엇을 왜`(한국어). 범위가 하나로 안 정해지면 `타입: …`. 예: `fix(display): 품절 나이 시험이 백그라운드 갱신과 경합하던 것을 고침`
- 타입: `feat` 새 기능·동작, `fix` 잘못된 동작·경합·깨진 시험, `refactor` 동작 같고 구조·이름·위치만, `perf` 성능이 목적, `test` 시험·부하 스크립트만, `docs` 문서·ADR·규칙 문서만, `build` Gradle·의존성·빌드 플러그인, `chore` 그 밖의 잡일. 운영 코드와 시험을 함께 바꾸면 운영 코드 기준입니다.
- 범위: 서비스 하나면 `order` `coupon` `notification` `user` `catalog` `display` `gateway`, 그 밖에 `system-test` `load` `infra` `rules` `build`. 여럿에 걸치면 생략합니다.
- 본문: 무엇을 왜 바꿨는지, 확인한 것(실행한 명령과 결과)을 씁니다. 커밋 하나는 혼자서도 빌드가 되는 단위입니다.
- 이슈 번호는 지어내지 않습니다. GitHub Issues를 쓰게 되면 본문에 `#번호`를 붙입니다.
