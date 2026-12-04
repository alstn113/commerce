검증·업무 실패만 공개 오류로 매핑하고, 내부 오류와 외부 연동 원문은 응답에서 제외합니다.

# 예외와 오류 응답

| 규칙 | 검사 방법 |
|---|---|
| HTTP 입력의 형식과 범위는 app의 Bean Validation(`spring-boot-starter-validation`), DTO 제약(`@field:Positive` 등), 진입점의 `@Valid`로 검사합니다(경로·쿼리 파라미터 제약도 확인). HTTP 밖에서도 지켜야 하는 업무 조건은 application·domain에서 검사합니다. | 의존성 검토, 잘못된 본문·경로·쿼리의 API 테스트, 업무 조건 단위 테스트 |
| 예외로 전파할 업무 실패는 서비스 공통 추상 클래스 `BaseException : RuntimeException`의 하위 타입 `XxxException`으로 정의하고(위치는 [배치표](dto.md)), 응답 계약에 필요한 값은 별도 프로퍼티로 둡니다. HTTP 상태와 공개 코드는 presentation에서 정합니다. | 컴파일, 예외 매핑 테스트 |
| `require`는 내부 호출 계약, `check`는 내부 불변식을 검사하며 실패는 내부 오류입니다. 내부 호출에서 생긴 `IllegalArgumentException`은 공통 500으로 처리합니다. Spring이 입력 오류로 분류한 요청은 400으로 응답하고, DTO 검증에 실패한 경우에는 `field`를 함께 보냅니다. 쿠폰 템플릿 생성(`CreateTemplateRequest`)처럼 서비스·도메인의 `require`가 입력 범위와 겹치면 DTO 제약으로 먼저 걸러 `require`에 닿지 않게 합니다. | 입력 검증과 내부 실패를 구분하는 API 테스트(`ErrorResponseApiTest`), 리뷰 |
| 외부 연동 어댑터는 최종 거절·일시 장애·결과 불명을 인터페이스 계약의 결과나 예외로 번역합니다. 공급자 오류의 원문과 타입은 어댑터 경계에서 처리합니다. | 응답·타임아웃·결과 불명에 대한 어댑터 테스트 |
| HTTP 상태와 공개 코드가 필요한 업무 예외만 `ErrorTypeMapping.kt`에 매핑합니다. 나머지는 공통 500으로 처리합니다. 원문 메시지와 스택은 응답에 싣지 않습니다. | 대표 API 오류 응답 테스트 |
| 오류 응답 본문은 모든 서비스에서 `{"code": "…"}`이고 검증 오류에만 `field`(DTO 속성 이름)가, 쿠폰 중복 발급에만 `userCouponId`가 더해집니다. 이를 위해 서비스마다 `GlobalExceptionHandler`가 `ResponseEntityExceptionHandler`를 상속하고 `handleExceptionInternal`을 재정의해 Spring MVC가 정한 상태와 헤더를 유지하고 오류 본문만 같은 모양으로 바꿉니다. 404·405·406·415는 상태에 맞는 공개 코드를, 그 밖의 4xx는 `BAD_REQUEST`를, 서버 오류는 `INTERNAL_SERVER_ERROR`를 사용합니다. display의 400은 기존 코드 `INVALID_EXHIBITION`을 유지합니다. `@ExceptionHandler(Exception::class)`는 그 밖의 예기치 않은 예외를 500 `INTERNAL_SERVER_ERROR`로 막고, 클라이언트가 연결을 끊은 오류(`DisconnectedClientHelper`)는 응답도 로그도 남기지 않습니다. 오류 응답의 `Content-Type`은 `createResponseEntity`에서 `application/json`으로 지정합니다. | `GlobalExceptionHandlerTest`(서비스마다 표준 예외·500·연결 끊김), `ErrorResponseApiTest`(실제 앱의 404·405·깨진 JSON) |
| DB 일시 장애(`TransientDataAccessException`·`DataAccessResourceFailureException`·`CannotCreateTransactionException`: 락 대기 초과·교착·풀 고갈·연결 실패)는 order·coupon·user·notification의 Advice가 503 `SERVICE_UNAVAILABLE`로 바꿉니다. 외부 연동과 Redis·OpenSearch 장애는 어댑터가 도메인 예외로 번역한 503을 쓰므로(위 규칙) catalog·display에는 이 핸들러가 없습니다. 제약 위반(`DataIntegrityViolationException`)은 입력 검증이 놓친 결함이라 500으로 둡니다. | `GlobalExceptionHandlerTest` |
| 쿠폰 사용 명령의 저장 가능한 응답은 `UsageCommandResult`·`UsageOutcome`으로 반환하고, 같은 명령을 다시 받으면 저장된 응답을 돌려줍니다. 선행 상태가 필요한 응답은 [전송 계약](architecture-messaging.md#현재-전송-계약)을 따릅니다. | 명령 기록·재전송 통합 테스트, API 테스트 |

## 로그

| 규칙 | 검사 방법 |
|---|---|
| 일반적인 4xx는 HTTP 상태 지표로 집계합니다. 예상된 서비스 일시 장애(503)는 예외 타입과 공개 오류 코드만 WARN 한 줄로 남깁니다. 예상 밖 500은 원인을 조사할 수 있도록 ERROR에 스택을 남깁니다. | 대표 예외 응답·로그 테스트, 리뷰 |
| HTTP Advice에서 기록하는 오류는 호출 경로에서 중복 기록하지 않습니다. 요청 밖에서 실행되는 배치·소비자는 해당 실행 경계에서 필요한 로그를 남깁니다. | 리뷰 |
| 원문 요청·응답, 인증값, 개인정보, 이를 포함할 수 있는 외부 예외 메시지는 로그에서 제외합니다. 오류 분류, 외부 상태 코드 등 허용된 값만 기록합니다. 외부 예외는 메시지 대신 클래스 이름(`javaClass.simpleName`, DLT 경보는 가장 안쪽 원인)과 토픽·파티션·오프셋·키 같은 식별자만 남깁니다(적체 나이 갱신 실패는 `cause=<클래스 이름>`). 우리 코드가 만든 `BaseException`의 메시지는 허용합니다. | `OrderEventListenerIT`(notification DLT 경보)·`RankingConsumerIT`(catalog), 리뷰 |

## 알려진 한계

- 서블릿 필터 단계의 거절(Spring Security 방화벽의 경로 거절 등)과 컨테이너 오류는 Advice를 거치지 않고 `/error`로 가서 Spring Boot 기본 본문(`timestamp`·`status`·`error`·`path`)이 나갑니다. 메시지·스택은 기본값(`never`)이라 실리지 않습니다. gateway가 직접 만드는 오류(경로 우회 400, 요청 제한 429, 라우트 없음 404, 업스트림 불가 503·504)도 서비스 오류 계약이 아닙니다([인증·gateway·서버 분리](architecture-edge.md#서버-분리와-내부-호출)).
- 쿠폰 사용 예약·조회(`/internal/v1/…`)의 요청 본문(`ReserveCouponRequest`)에는 Bean Validation이 없고 값 검사는 서비스의 결과(`UsageOutcome`)로 돌려줍니다. 입력 범위를 `400`으로 걸러야 하면 DTO 제약을 더합니다.
- PG 취소 어댑터는 이미 취소된 결제(`ALREADY_CANCELED_PAYMENT`)의 예외만 무시하고 다른 `TossPaymentsApiException`은 번역 없이 던집니다. 이 경로를 바꿀 때 외부 연동 번역 규칙을 적용합니다.
