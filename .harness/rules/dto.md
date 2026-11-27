# DTO 위치와 이름

계층마다 자기 DTO를 갖고, 계층을 넘을 때 변환합니다. 한 파일에 DTO 하나입니다. 이름의 접미어만 보고 「어느 계층의, 들어오는 것인지 나가는 것인지」가 보여야 합니다.

| 계층 | 들어오는 것 | 나가는 것 |
|---|---|---|
| presentation (`presentation/api/dto/`) | `XxxRequest`(본문), `XxxParams`(쿼리 문자열·경로 값 묶음) | `XxxResponse` |
| application (`application/dto/`) | `XxxCommand`(상태를 바꿈), `XxxQuery`(읽기만) | `XxxResult` |
| Kafka (`presentation/consumer/dto/` · `infra/kafka/dto/`) | `XxxMessage` | `XxxMessage` |
| 외부 API (`infra/<연동>/dto/`) | `XxxResponse` | `XxxRequest` |
| 영속성 (`infra/persistence/`) | `XxxEntity`(엔티티), `XxxProjection`(일부 컬럼만 읽는 쿼리 결과) | 같음 |
| 도메인 이벤트 (`domain/event/`) | `과거형 + Event`(`PaymentApprovedEvent`) | 같음 |

## 이름 짓기

- presentation: `동작 + 대상 + Request`(`PlaceOrderRequest`), `대상 + Response`(`OrderResponse`), `대상 + 조건 + Params`(`OrderSearchParams`).
- application: `유스케이스 + Command`(`PlaceOrderCommand`), `대상 + 조건 + Query`(`UserCouponsQuery`), `대상 + Result`(`OrderResult`). 읽기 결과도 `Result`입니다(`View`·`Projection`·`Info`를 따로 두지 않습니다).
- 이 이름표는 [CQRS 패턴(Microsoft Azure Architecture Center)](https://learn.microsoft.com/en-us/azure/architecture/patterns/cqrs)의 「바꾸는 요청(Command)과 읽는 요청(Query)을 나눈다」를 따른 것입니다. 저장소는 하나이고 모델을 둘로 나누지는 않습니다. 입력 이름만 나눠 Service가 상태를 바꾸는지 이름으로 보이게 합니다.
- `Dto`·`Req`·`Res`·`Info`·`Data`·`Vo`·`View`·`Row`·`Summary` 같은 접미어를 쓰지 않습니다.

## Event와 Message

둘은 다른 것입니다. **Event는 「일어난 사실」이라는 뜻이고, Message는 「브로커로 실어 나르는 바이트의 모양」입니다.**

| | Event | Message |
|---|---|---|
| 무엇 | 도메인에서 일어난 일(결제가 승인됐다) | Kafka 토픽에 직렬화해 싣는 본문 |
| 어디 | `domain/event/XxxEvent` | 보내는 쪽 `infra/kafka/dto/XxxMessage`, 받는 쪽 `presentation/consumer/dto/XxxMessage` |
| 범위 | 한 서비스 안, `ApplicationEventPublisher`로 메모리 안에서 | 서비스 사이, 계약(필드 이름·타입이 바뀌면 받는 쪽이 깨짐) |
| 담는 것 | domain 값(ID·금액·시각) | 계약 필드만, 버전을 올릴 수 있게 |

- 근거는 [Microsoft .NET 마이크로서비스 가이드의 도메인 이벤트 설계](https://learn.microsoft.com/en-us/dotnet/architecture/microservices/microservice-ddd-cqrs-patterns/domain-events-design-implementation)입니다. 이 문서는 같은 도메인 안 메모리에서 도는 **도메인 이벤트**와, 서비스 사이 메시지 버스로 가는 **통합 이벤트**([통합 이벤트 기반 통신](https://learn.microsoft.com/en-us/dotnet/architecture/microservices/multi-container-microservice-net-applications/integration-event-based-microservice-communications))를 나눕니다. 우리는 앞엣것을 `XxxEvent`, 뒤엣것의 직렬화 본문을 `XxxMessage`라고 부릅니다.
- Kafka로 보내는 명령(쿠폰 확정 요청)도 `XxxMessage`입니다(`ConfirmCouponUsageMessage`). 사실이냐 명령이냐는 이름의 앞부분(과거형이냐 동사냐)이 말합니다.
- 서비스 안 도메인 이벤트를 받아 outbox에 Message로 기록하는 일은 infra가 합니다. domain은 Message를 모릅니다.

## Projection과 Summary

- **Projection은 영속성 용어입니다.** [Spring Data JPA 공식 문서](https://docs.spring.io/spring-data/jpa/reference/repositories/projections.html)에서 Projection은 「엔티티 전체 대신 일부 속성만 읽어 오는 쿼리 결과」입니다. 그래서 `XxxProjection`은 `infra/persistence/repository/`의 Querydsl·Spring Data 반환 타입으로만 쓰고, 어댑터가 domain 모델이나 `XxxResult`로 바꿔 올립니다. application과 presentation에는 나오지 않습니다.
- **Summary는 접미어로 쓰지 않습니다.** 무엇의 요약인지 이름이 말하지 않기 때문입니다. 배치·대사의 결과는 `XxxResult`(`SettlementReconciliationResult`)입니다. 「정산 요약서」처럼 업무에 정말 있는 개념일 때만 domain 이름으로 씁니다.
- 읽기 port는 domain 모델 대신 `XxxResult`를 바로 돌려줘도 됩니다(조회 전용이라 규칙이 없는 경우). 바꾸는 port는 domain 모델을 주고받습니다.

## 변환

- Controller는 `Request`·`Params`를 `Command`·`Query`로 바꿔 Service를 부르고, `Result`를 `Response`로 바꿔 내보냅니다. Service는 `Request`·`Response`를 모릅니다.
- 변환은 받는 쪽 `companion object`의 `from`(`OrderResponse.from(result)`)이나 보내는 쪽의 `toCommand()`·`toQuery()`(`request.toCommand(userId)`)입니다.
- 인자가 하나뿐인 Service는 Command·Query를 만들지 않고 값을 그대로 받아도 됩니다.
- 응답 JSON의 필드 이름과 모양은 계약입니다. DTO로 바꿀 때 필드 이름·타입·null 여부를 바꾸지 않습니다.
- `Map<String, Any?>`를 요청·응답·결과로 쓰지 않습니다.
