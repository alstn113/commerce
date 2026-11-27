검증·업무 실패만 공개 오류로 매핑하고, 내부 오류와 외부 연동 원문은 응답에서 제외합니다.

# 예외와 오류 응답

| 규칙 | 검사 방법 |
|---|---|
| HTTP 입력의 형식과 범위는 app의 Bean Validation 의존성(`spring-boot-starter-validation`), DTO 제약(`@field:Positive` 등), 진입점의 `@Valid`로 검사합니다. 경로·쿼리 파라미터의 직접 제약도 적용되는지 확인합니다. HTTP 밖에서도 지켜야 하는 업무 조건은 application·domain에서 검사합니다. | 의존성 검토, 잘못된 본문·경로·쿼리의 API 테스트, 업무 조건 단위 테스트 |
| 예외로 전파할 업무 실패는 서비스 공통 추상 클래스 `BaseException : RuntimeException`의 하위 타입으로 정의합니다. 파일 위치는 [배치표](dto.md)를 따릅니다. 상황을 드러내는 `XxxException`을 쓰고, 응답 계약에 필요한 값은 별도 프로퍼티로 둡니다. HTTP 상태와 공개 코드는 presentation에서 정합니다. | 컴파일, 예외 매핑 테스트 |
| `require`는 내부 호출 계약, `check`는 내부 불변식을 검사합니다. 이 실패는 내부 오류로 처리합니다. Advice는 `IllegalArgumentException` 전체를 400으로 매핑하지 않습니다. 검증 오류에만 지정된 4xx와 공개 필드를 반환합니다. | 입력 검증과 내부 실패를 구분하는 API 테스트, 리뷰 |
| 외부 연동 어댑터는 최종 거절·일시 장애·결과 불명을 포트 계약의 결과나 예외로 번역합니다. 공급자 오류의 원문과 타입은 어댑터 경계에서 처리합니다. | 응답·타임아웃·결과 불명에 대한 어댑터 테스트 |
| 서비스의 `ApiExceptionHandler`가 `ErrorType`과 `ErrorTypeMapping.kt`의 `errorTypeOf`를 통해 HTTP 상태·공개 코드·허용 필드만 반환합니다. 매핑이 빠진 오류는 일반 500으로 처리합니다. 원문 메시지와 스택은 응답에 싣지 않습니다. | API 테스트, 예외 매핑 테스트 |
| HTTP에 노출할 모든 구체 `BaseException` 하위 타입의 매핑을 검사합니다. 중간 추상 타입을 거치는 간접 상속도 포함합니다. 주문·쿠폰의 `ErrorTypeMappingTest`는 컴파일된 클래스를 `BaseException`에 할당 가능한지로 찾습니다(추상 타입 제외). | 예외 매핑 테스트, 대표 상태·공개 코드 API 테스트 |
| 쿠폰 사용 명령의 저장 가능한 응답은 `UsageCommandResult`·`UsageOutcome`으로 반환합니다. 같은 명령을 다시 받으면 저장된 응답을 돌려줍니다. HTTP 상태는 presentation에서 정합니다. 기록 형식을 바꿀 때는 새 마이그레이션으로 옮깁니다. 선행 상태가 필요한 응답은 [전송 계약](architecture.md#현재-전송-계약)을 따릅니다. | 명령 기록·재전송 통합 테스트, API 테스트 |

현재 쿠폰 API에는 `@Valid` 적용과 Bean Validation 의존성이 확인되지 않습니다. 쿠폰 Advice에는 `IllegalArgumentException`을 400으로 변환하는 분기가 있고, PG 취소 어댑터에는 일부 `TossPaymentsApiException`이 그대로 전파되는 경로가 있습니다. 해당 경계를 변경할 때 위 규칙과 테스트를 적용합니다.

## 로그

| 규칙 | 검사 방법 |
|---|---|
| 작업명, 공개 오류 코드, 추적 가능한 ID를 남깁니다. 4xx는 INFO, 5xx 업무 실패는 WARN, 매핑 누락과 그 밖의 예기치 않은 실패는 ERROR를 기본으로 합니다. | 리뷰 |
| 원문 요청·응답, 인증값, 개인정보, 이를 포함할 수 있는 외부 예외 메시지는 로그에서 제외합니다. 오류 분류, 외부 상태 코드 등 허용된 값만 기록합니다. | 리뷰 |
