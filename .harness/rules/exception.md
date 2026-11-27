# 예외와 오류 응답

의도한 실패는 예외로 던지고, HTTP로 옮기는 일은 presentation 한 곳이 합니다.

## 의도한 실패는 `BaseException`

- 서비스마다 `application/exception/BaseException`(`abstract class BaseException(message: String? = null, cause: Throwable? = null) : RuntimeException(message, cause)`)을 둡니다.
- 의도한 실패는 전부 `BaseException`의 하위 클래스입니다. 이름은 `상황 + Exception`(`OrderNotFoundException`, `OrderNotPayableException`)이고, 파일 하나에 하나입니다.
- 예외는 HTTP 상태도 오류 코드도 모릅니다. 상태·코드를 들려 보내지 않습니다(`ApiException(409, "...")` 금지).
- 응답 계약에 실어야 하는 값(예: 쿠폰을 쥔 결제 시도 ID)은 예외의 프로퍼티로 둡니다.
- 외부 연동 실패(PG 타임아웃, 쿠폰 서비스 장애)는 `infra`가 port에 정의된 예외로 바꿔 올립니다. application은 `TossApiException` 같은 연동 전용 예외를 모릅니다.

## `require`·`check`는 프로그래밍 오류에만

| | 무엇을 지키나 |
|---|---|
| `require` | 호출자가 내부 계약에 맞는 값을 넘겼는가 |
| `check` | 지금 상태가 내부 불변식을 만족하는가 |

가르는 질문은 「이게 터지면 고칠 것이 코드인가, 사용자의 요청인가」입니다. 코드면 `require`·`check`(500), 요청이면 커스텀 예외입니다. 사용자 입력은 Request DTO의 검증(`@field:Positive` 등)이 먼저 막습니다.

## presentation이 `ErrorType`으로 옮깁니다

- `presentation/api/exception/ErrorType`(enum)이 HTTP 상태와 응답 `code` 문자열을 갖습니다. 응답 `code`는 계약이라 바꾸지 않습니다.
- `presentation/api/exception/ErrorTypeMapping.kt`의 최상위 함수 `errorTypeOf(exception: BaseException): ErrorType`이 `when`으로 예외를 분류합니다. 모든 하위 예외를 명시하고, 빠진 예외는 맨 끝에서 `INTERNAL_SERVER_ERROR`(500 + ERROR 로그)로 떨어집니다. `ErrorTypeMappingTest`가 소스를 훑어 하위 예외가 전부 `when`에 있는지 확인하므로, 예외를 새로 만들면 분기를 넣어야 테스트가 통과합니다.
- `@RestControllerAdvice` 하나(`ApiExceptionHandler`)가 응답을 조립합니다. 4xx는 INFO, 5xx로 매핑된 업무 예외는 WARN, 그 밖의 예외는 ERROR로 남깁니다.
- 예외 메시지 원문과 스택은 클라이언트에 내보내지 않습니다.

## 예외가 아니라 값으로 돌려주는 곳

쿠폰 사용 명령(reserve·confirm·release·restore)의 답은 명령 기록에 저장해 같은 명령이 다시 오면 그대로 돌려줍니다. 실패도 기록해야 하는 답이라 예외가 아니라 결과 값(`UsageCommandResult`)입니다. 결과의 종류는 HTTP 숫자가 아니라 enum(`UsageOutcome`)으로 두고, 숫자로 바꾸는 일은 presentation이 합니다. 저장 형식이 바뀌면 새 마이그레이션으로 옮깁니다.
