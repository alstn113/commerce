# DTO 위치와 이름

계층마다 자기 DTO를 갖고, 계층을 넘을 때 변환합니다. 한 파일에 DTO 하나입니다. 이름의 접미어만 보고 「어느 계층의, 들어오는 것인지 나가는 것인지」가 보여야 합니다.

| 계층 | 들어오는 것 | 나가는 것 |
|---|---|---|
| presentation (`presentation/api/dto/`) | `XxxRequest`(본문), `XxxParams`(쿼리 문자열·경로 값 묶음) | `XxxResponse` |
| application (`application/dto/`) | `XxxCommand`(상태를 바꿈), `XxxQuery`(읽기만) | `XxxResult` |
| Kafka (`presentation/consumer/dto/` · `infra/kafka/dto/`) | `XxxMessage` | `XxxMessage` |
| 외부 API (`infra/<연동>/dto/`) | `XxxResponse` | `XxxRequest` |
| 영속성 (`infra/persistence/entity/`) | `XxxEntity` | `XxxEntity` |
| 도메인 이벤트 (`domain/event/`) | 과거형 이름(`PaymentApproved`) | 같음 |

## 이름 짓기

- presentation: `동작 + 대상 + Request`(`PlaceOrderRequest`), `대상 + Response`(`OrderResponse`), `대상 + 조건 + Params`(`OrderSearchParams`).
- application: `유스케이스 + Command`(`PlaceOrderCommand`), `대상 + 조건 + Query`(`UserCouponsQuery`), `대상 + Result`(`OrderResult`). 읽기 결과도 `Result`입니다(`View`·`Projection`·`Info`를 따로 두지 않습니다).
- 이 이름표는 [CQRS](https://martinfowler.com/bliki/CQRS.html)의 「바꾸는 요청(Command)과 읽는 요청(Query)을 나눈다」를 따른 것입니다. 저장소는 하나이고 모델을 둘로 나누지는 않습니다. 입력 이름만 나눠 Service가 상태를 바꾸는지 이름으로 보이게 합니다.
- `Dto`·`Req`·`Res`·`Info`·`Data`·`Vo`·`View` 같은 접미어를 쓰지 않습니다.

## 변환

- Controller는 `Request`·`Params`를 `Command`·`Query`로 바꿔 Service를 부르고, `Result`를 `Response`로 바꿔 내보냅니다. Service는 `Request`·`Response`를 모릅니다.
- 변환은 받는 쪽 `companion object`의 `from`(`OrderResponse.from(result)`)이나 보내는 쪽의 `toCommand()`·`toQuery()`(`request.toCommand(userId)`)입니다.
- 인자가 하나뿐인 Service는 Command·Query를 만들지 않고 값을 그대로 받아도 됩니다.
- 응답 JSON의 필드 이름과 모양은 계약입니다. DTO로 바꿀 때 필드 이름·타입·null 여부를 바꾸지 않습니다.
- `Map<String, Any?>`를 요청·응답·결과로 쓰지 않습니다.
