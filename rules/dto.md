# DTO 위치와 이름

계층마다 자기 DTO를 갖고, 계층을 넘을 때 변환합니다. 한 파일에 DTO 하나입니다.

| 어디 | 폴더 | 이름 | 예 |
|---|---|---|---|
| HTTP로 받는 것 | `presentation/api/dto/` | `동작 + 대상 + Request` | `PlaceOrderRequest` |
| HTTP로 내보내는 것 | `presentation/api/dto/` | `대상 + Response` | `OrderResponse` |
| Kafka로 받는 것 | `presentation/consumer/dto/` | `사건 + Message` | `OrderEventMessage` |
| Kafka로 보내는 것 | `infra/kafka/dto/` | `사건 + Message` | `IssueRequestMessage` |
| 외부 API(토스·쿠폰)와 주고받는 것 | `infra/<연동>/dto/` | `외부 동작 + Request`·`Response` | `TossConfirmRequest` |
| application 입력 | `application/dto/` | `유스케이스 + Command` | `PlaceOrderCommand` |
| application 출력 | `application/dto/` | `대상 + Result` | `OrderResult` |
| 조회 전용 읽기 모델 | `application/dto/` | `대상 + View` | `CartView` |

- `Dto`·`Req`·`Res`·`Info`·`Data` 같은 접미어를 쓰지 않습니다.
- Controller는 `Request`를 `Command`로 바꿔 Service를 부르고, `Result`를 `Response`로 바꿔 내보냅니다. Service는 `Request`·`Response`를 모릅니다.
- 변환은 받는 쪽의 `companion object`의 `from`(`OrderResponse.from(result)`)이나 보내는 쪽의 `toCommand()`(`request.toCommand(userId)`)입니다.
- 인자가 하나뿐인 Service는 Command를 만들지 않고 값을 그대로 받아도 됩니다.
- 응답 JSON의 필드 이름과 모양은 계약입니다. DTO로 바꿀 때 필드 이름·타입·null 여부를 바꾸지 않습니다.
- `Map<String, Any?>`를 요청·응답·결과로 쓰지 않습니다.
