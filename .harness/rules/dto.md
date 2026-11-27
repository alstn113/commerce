타입은 계약을 소유한 계층에 두고, 계층을 넘을 때 변환합니다.

# DTO·폴더 배치

패키지는 `com.daon.commerce.<서비스>.<도메인>.<계층>`입니다(Gradle `group`은 `com.daon.commerce.<서비스>`입니다. 서비스마다 `core`·`infra`·`app`이 있어 그룹이 같으면 의존성 해석에서 충돌합니다). 단일 도메인 서비스는 `<도메인>`을 생략합니다. `common`은 여러 도메인이 공유하는 코드에 씁니다.

| 모듈 | 패키지 아래 폴더 | 타입과 책임 | 검사 방법 |
|---|---|---|---|
| core | `domain/`, `domain/service/` | 도메인 모델과 값, 여러 모델의 순수 규칙을 맡는 도메인 서비스 | `LayerRuleTest`, 리뷰 |
| core | `domain/event/` | 서비스 안에서 일어난 사실을 담는 `XxxEvent`. `OrderExpiredEvent`처럼 일어난 일을 이름으로 쓰고 ID·금액·시각 등 필요한 값만 담습니다. | 리뷰 |
| core | `application/`, `application/port/` | 유스케이스 Service와 공유 조율 Handler, 나가는 포트 인터페이스. 영속성 포트는 `XxxRepository`, 그 밖의 외부 시스템 포트는 `XxxPort`(메시지 발행은 `XxxPublishPort`)입니다. `ArchitectureTest`는 이 폴더의 최상위 타입이 인터페이스이고 `Repository`·`Port`로 끝나는지만 보며, `PublishPort` 구분과 폴더 밖에 둔 포트는 리뷰가 봅니다. | `LayerRuleTest`, `ArchitectureTest`, 리뷰 |
| core | `application/dto/` | 상태를 바꾸는 `XxxCommand`, 읽는 `XxxQuery`, 반환하는 `XxxResult`. 저장할 내부 기록에는 `LoggedCommand`처럼 역할 이름을 씁니다. | 리뷰 |
| core | `application/exception/` | 도메인의 업무 예외와 서비스 공통 `BaseException`. 공통 베이스는 앞에 `common/`을 붙이고 단일 도메인 서비스는 생략합니다. | 예외 매핑 테스트, 리뷰 |
| infra | `infra/persistence/`, `infra/persistence/entity/` | `XxxPersistenceAdapter`, `XxxEntity`와 영속성 전용 식별자 | `LayerRuleTest`, `ArchitectureTest`(엔티티 위치), 리뷰 |
| infra | `infra/persistence/repository/` | `XxxJpaRepository`, `XxxQueryRepository`, 일부 필드만 읽는 `XxxProjection`. 어댑터가 투영을 도메인 값이나 `XxxResult`로 변환합니다. | 리뷰 |
| infra | `infra/<연동>/`, `infra/<연동>/dto/` | Kafka·Redis·PG·쿠폰 HTTP 등 연동 어댑터. 어댑터가 감싸는 전송 계층 인터페이스는 `XxxClient`입니다. 외부 HTTP 본문은 보내는 `XxxRequest`와 받는 `XxxResponse`로 정의합니다. Kafka 발행 본문은 `infra/kafka/dto/`의 `XxxMessage`입니다. | `LayerRuleTest`, 계약 테스트, 리뷰 |
| infra | `infra/<연동>/config/` | 해당 어댑터에만 쓰는 설정. 영속성 전용 설정은 `infra/persistence/config/`에 둡니다. | `ArchitectureTest`(`Config` 접미사), 리뷰 |
| app | 서비스 루트, `config/` | 애플리케이션 진입점과 서비스 조립 설정. 보안 필터 체인은 `config/SecurityConfig`입니다. | Gradle 컴파일, `ArchitectureTest`(`Config` 접미사), 리뷰 |
| app | `presentation/api/`, `presentation/api/dto/` | Controller, 요청 본문의 `XxxRequest`, 쿼리·경로 값을 묶는 `XxxParams`, 응답의 `XxxResponse` | API 테스트, `ArchitectureTest`(Controller 위치), 리뷰 |
| app | `presentation/api/CurrentUserId` | 토큰 `sub`를 사용자 ID로 받는 파라미터 애노테이션. 사용자 ID는 `Request`·`Params`·경로에 두지 않고 이것으로 받아 `Command`·`Query`에 넣습니다. 여러 도메인 서비스는 `common/` 아래에 둡니다. | 위조 헤더·토큰 없음 API 테스트 |
| app | `presentation/api/exception/` | 서비스 공통 Advice, 오류 분류와 매핑, 401 본문을 쓰는 `UnauthorizedEntryPoint`. 서비스 공통 예외와 같은 `common` 생략 기준을 적용합니다. | 예외 매핑 테스트, API 테스트 |
| app | `presentation/scheduler/`, `presentation/consumer/`, `presentation/event/` | 스케줄러(`XxxScheduler`), 브로커 소비자, 서비스 내부 이벤트를 받을 때의 진입점. 수신 본문은 `presentation/consumer/dto/`의 `XxxMessage`입니다. | `LayerRuleTest`, `ArchitectureTest`(스케줄러·소비자 위치), 통합 테스트 |

한 폴더의 `.kt` 파일은 15개까지를 탐색 기준으로 삼습니다. 계층·계약 폴더는 파일이 하나여도 둘 수 있습니다. 15개를 넘으면 같이 바뀌는 업무를 기준으로 나눌지 리뷰에서 판단합니다.

## 이름과 변환

| 규칙 | 검사 방법 |
|---|---|
| 경계 DTO는 배치표의 접미사를 사용하고 앞부분은 동작·대상·조회 조건을 드러냅니다. 예시는 `PlaceOrderRequest`, `OrderSearchParams`, `IssueFirstComeCommand`, `OrderResult`입니다. `Dto`·`Req`·`Res`·`Info`·`Data`·`Vo`·`View`·`Row`·`Summary`·`Props`·`Configuration`·`Util`·`Utils`·`ReplyBody`를 타입 이름의 접미사로 쓰지 않습니다. | `CodeRuleTest`(`Data`는 빼고 검사하니 리뷰가 함께 봅니다), 업무 이름은 리뷰 |
| Controller·Consumer는 `Request`·`Params`·`Message`를 `Command`(상태를 바꿈)·`Query`(읽기)로 만들어 Service에 넘깁니다. 값을 풀어 넘기지 않고(`createProduct(request.name, request.price)` 금지), 경로 값 하나만 받는 조회도 `XxxQuery(id)`로 감쌉니다. Service의 `invoke` 입력은 Command나 Query 하나이고, 입력이 없는 배치만 예외입니다. application의 `Result`는 HTTP 상태와 `Response`로 옮깁니다. 변환에는 `toCommand()`·`toQuery()`·`from(...)`을 사용합니다. API 리팩터링 시 상태·공개 코드·JSON 필드 이름과 타입·null 여부를 보존합니다. | API 계약 테스트, 리뷰 |
| 읽기 포트는 도메인 값이나 조회 전용 `Result`를 반환할 수 있습니다. 쓰기 포트는 도메인 값·내부 기록·원자적 갱신 결과를 주고받습니다. 영속성 및 전송 타입은 해당 어댑터 경계 안에 둡니다. | `LayerRuleTest`, 리뷰 |
| 요청·응답·결과는 타입으로 정의합니다. 기존 주문 사건의 `data` 형태는 아래 메시지 계약으로 보존합니다. 내부 `Event`를 외부 메시지로 남길 때 application이 기록을 조율하고, 발행 어댑터가 `Message` 변환과 직렬화를 맡습니다. outbox를 쓰면 해당 저장 어댑터에서 직렬화합니다. | 계약 테스트, 리뷰 |

## 메시지 계약

| 규칙 | 검사 방법 |
|---|---|
| 토픽마다 키, 식별자 또는 중복 제거 키, ack 시점, 재처리 책임을 정합니다. 현재 값은 [전송 계약](architecture-messaging.md#현재-전송-계약)에 기록합니다. 발행과 재전송·DLT 재처리는 최초에 저장한 메시지 ID 또는 중복 제거 키를 유지합니다. | 소비자·릴레이 통합 테스트 |
| 기존 `order-events` JSON을 v1 fixture로 고정합니다. 현재 JSON에는 버전 필드가 없으며 `eventId`·`type`·`orderId`·`userId`·`occurredAt`·`data`를 보냅니다. 사건 종류별 `data` 필드도 계약에 포함합니다. | 추가할 계약 테스트에서 발행 JSON과 수신 역직렬화를 함께 확인합니다. |
| `coupon-usage-commands`·`coupon-usage-results`도 버전 필드 없이 `contracts/<토픽>/v1/` fixture로 고정합니다. 명령은 `commandId`·`type`·`orderId`·`usageId`·`data`, 결과는 `commandId`·`orderId`·`usageId`·`type`·`kind`·`outcome`(보상일 때 `compensationCouponId`·`expiresAt`)입니다. 두 토픽은 `x-internal-signature` 헤더로 서명하고 `contracts/usage-signature/v1/vector.json`이 order·coupon 구현의 서명 일치를 고정합니다. | `CouponCommandContractIT`, `UsageCommandListenerIT`, `UsageResultMessageTest`, `HmacMessageSignerTest` |
| 기존 소비자가 무시할 수 있는 선택 필드 추가는 호환 변경입니다. 필수 필드 추가, 필드 삭제·이름 변경, 타입·의미 변경은 별도 버전과 소비자 전환 순서를 정합니다. 양쪽 버전이 동시에 처리될 때 중복 제거 기준도 정합니다. | 구버전 fixture와 신구 생산자·소비자 조합 테스트, 리뷰 |

메시지와 공용 fixture의 테스트 위치는 [테스트 규칙](testing.md)을 따릅니다.
