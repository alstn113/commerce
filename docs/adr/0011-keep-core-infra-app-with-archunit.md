---
status: accepted
date: 2026-12-01
---

# 0011. 서비스의 세 모듈을 유지하고 ArchUnit으로 계층 간 의존을 검사합니다

서비스 여섯 곳에서 `core`·`infra`·`app` 구성을 유지합니다. `app`은 Spring Boot 진입점과 빈 조립, 컨트롤러·소비자·스케줄러(presentation)를 맡습니다. 조립에는 infra가 필요하지만 presentation이 infra 구현을 직접 참조하면 ArchUnit 시험이 실패합니다. gateway는 별도 `app` 모듈 하나로 구성합니다. [서비스와 모듈 규칙](../../.claude/rules/architecture.md#서비스와-모듈)

아래 화살표는 주문 서비스의 코드가 참조하는 타입을 가리킵니다. 실행 시에는 Spring이 `PaymentGateway` 자리에 `TossPaymentsAdapter`를 주입합니다.

```mermaid
flowchart TB
    accTitle: 주문 서비스의 모듈과 의존 방향
    accDescr: app의 컨트롤러는 core의 결제 서비스에 의존하고, infra의 토스 어댑터는 core의 PaymentGateway를 구현합니다. app의 빈 설정이 두 모듈을 조립합니다.
    subgraph app["app"]
        api["결제 컨트롤러"]
        wiring["Spring 빈 조립"]
    end
    subgraph core["core"]
        service["ConfirmPaymentService"]
        port["PaymentGateway"]
        service --> port
    end
    subgraph infra["infra"]
        adapter["TossPaymentsAdapter"]
    end
    api --> service
    wiring --> core
    wiring --> infra
    adapter -->|"구현"| port
```

## 어떤 문제를 풀었나

2026-12-01 커밋 `b30e96bd` 기준으로 presentation에서 infra를 직접 참조한 클래스는 order의 개발용 `DevController` 하나였습니다. 컨트롤러가 `FakeTossPayments`를 직접 받아 호출했기 때문에 계층 검사에서 생성자·필드·메서드 호출 7건을 예외로 뒀습니다.

컨트롤러가 core의 `DevPaymentGatewayControl`에 의존하도록 바꾸고 가짜 PG가 이 인터페이스를 구현하게 했습니다. 개발용 인터페이스가 core에 남지만 구현 빈은 로컬·시험 환경에서만 등록합니다. 이제 계층 검사에서 예외를 허용하지 않습니다. 단, 잘못된 참조도 컴파일은 되므로 CI에서 검사를 계속 실행해야 합니다. [개발용 PG 인터페이스](../../services/order/core/src/main/kotlin/com/commerce/order/payment/application/DevPaymentGatewayControl.kt) · [계층 검사](../../tests/system/src/test/kotlin/com/commerce/system/support/ArchitectureTest.kt)

## 대안과 비용

| 검토한 대안 | 이 저장소에 적용할 때의 판단 |
|---|---|
| 진입점과 조립을 서비스별 `boot` 모듈로 이동 | presentation에서 infra를 참조하면 컴파일이 실패합니다. 이 대안을 택했다면 당시 프로젝트 수가 21개에서 27개로 늘고 Spring 컨텍스트를 띄우는 시험 119개와 시험 도우미를 옮겨야 했습니다. 빌드 설정과 경로 참조도 바뀝니다. 빌드·CI 시간 차이는 측정하지 않았습니다. |
| `app`에서 infra에 `runtimeOnly`로 의존 | 모듈을 추가하지 않고 컴파일 단계에서 참조를 막을 수 있습니다. 당시 infra 타입을 쓰던 조립 설정 8곳에서 어댑터 생성, 토픽 상수, 설정 속성의 위치를 재검토해야 했습니다. 컴파일 단계의 차단이 필요해지면 먼저 시도할 대안입니다. |
| 어댑터 종류마다 별도 Gradle 모듈 구성 | 웹·영속성 라이브러리를 어댑터별로 제한할 수 있습니다. 당시에도 Gradle이 core의 외부 라이브러리 의존을 제한했고, 서비스별로 모듈을 5개 이상 두면 전체 프로젝트가 30개를 넘을 것으로 봤습니다. |
| Spring Modulith로 패키지 의존 검증 | 패키지 접근과 순환을 검사할 수 있습니다. 이미 ArchUnit이 같은 의존을 검사하므로 도구를 추가할 이득이 작았습니다. |

위 대안 중 어느 방식을 쓰더라도 서비스 내부 도메인의 순환과 트랜잭션 위치처럼 Gradle 모듈만으로 표현할 수 없는 규칙은 따로 검사해야 합니다.

## 재검토 (2026-12-03): presentation을 api·worker 모듈로 나눔

모든 서비스에서 컨트롤러를 `<서비스>:api`, 스케줄러·Kafka 소비자를 `<서비스>:worker` 모듈로 옮기고 `app`을 `boot`로 이름을 바꿔 진입점·설정·리소스·통합 시험만 남겼습니다. 해당 코드가 없는 서비스는 그 모듈을 만들지 않았습니다(user는 `worker` 없음). gateway는 컨트롤러·스케줄러가 없는 WebFlux 라우터라 나눌 presentation이 없어 `app`을 `boot`로 이름만 바꿨습니다. jar 이름 `<서비스>-service.jar`는 그대로입니다.

이유는 둘입니다. 프로필은 원래 환경(local·test·운영)을 고르는 기능이라 역할 구분에 쓰면 이름 오타가 조용히 전부 띄웠고, 설정 클래스가 컨트롤러와 한 모듈에 섞여 있었습니다. 이제 api·worker 모듈은 core만 보고 infra·설정을 컴파일 단계에서 참조하지 못합니다. 소비자가 쓰던 토픽·그룹·컨테이너 팩토리 상수는 소비자 클래스로 옮기고 설정이 그것을 참조하며, 스케줄러가 쓰던 설정 값은 `@Value` 생성자 인자로 받습니다. 쿠폰 발급 요청 토픽처럼 발행(infra)과 소비(worker)가 한 서비스에 있어 상수를 공유할 수 없는 곳은 `IssueRequestTopicTest`가 둘이 같은지 대조합니다.

역할 프로필(`api`·`worker` 프로필과 이를 거는 메타 애너테이션)은 모든 서비스에서 없앴습니다. 서비스마다 실행 jar는 하나이고 모든 인스턴스가 컨트롤러·스케줄러·소비자를 함께 돌립니다(배치는 ShedLock·임대로 겹치지 않음. 예외는 태스크마다 자기 캐시를 채우는 display 예열로, 락 없이 모든 태스크에서 돌아도 같은 값을 다시 쓸 뿐입니다). HTTP와 배치를 따로 늘려야 하면 그 서비스의 `boot`를 `boot-api`·`boot-worker` 둘로 쪼갭니다. 프로젝트 수는 21개에서 32개로 늘었습니다.

## 검증과 재검토 조건

`./gradlew :tests:system:test --tests '*ArchitectureTest*'`로 계층 의존을 검사합니다. `DevControllerApiTest`는 개발용 결제 호출을, `DevControllerProfileTest`는 프로필에 따른 빈 등록을 확인합니다.

계층 검사에 다시 예외를 둬야 하거나, 한 서비스에 별도 실행 JAR가 둘 이상 필요하거나, 팀이 나뉘어 presentation과 infra의 소유권을 분리해야 할 때 재검토합니다. api와 worker를 따로 늘려야 하면 해당 서비스의 `boot`를 `boot-api`·`boot-worker`로 쪼갭니다. [서버 역할 분리](../../.claude/rules/architecture-edge.md)

## 검토 당시 참고 자료

- [우아한형제들 — 멀티모듈 설계 이야기 with Spring, Gradle](https://techblog.woowahan.com/2637/)
- [토스 — 테스트 의존성 관리로 높은 품질의 테스트 코드 유지하기](https://toss.tech/article/how-to-manage-test-dependency-in-gradle)
- [Gradle — The Java Library Plugin](https://docs.gradle.org/current/userguide/java_library_plugin.html)
- [Gradle — Best Practices for Structuring Builds](https://docs.gradle.org/current/userguide/best_practices_structuring_builds.html)
- [여기어때 기술블로그 — 멀티모듈 프로젝트, 왜 그리고 어떻게 해야 할까?](https://techblog.gccompany.co.kr/%EB%A9%80%ED%8B%B0%EB%AA%A8%EB%93%88-%ED%94%84%EB%A1%9C%EC%A0%9D%ED%8A%B8-%EC%99%9C-%EA%B7%B8%EB%A6%AC%EA%B3%A0-%EC%96%B4%EB%96%BB%EA%B2%8C-%ED%95%B4%EC%95%BC-%ED%95%A0%EA%B9%8C-15be2b6733b8)
- [Spring Modulith — Fundamentals](https://docs.spring.io/spring-modulith/reference/fundamentals.html)
- [Verification](https://docs.spring.io/spring-modulith/reference/verification.html)
- [AWS 규범 지침 — Hexagonal architectures: Best practices](https://docs.aws.amazon.com/prescriptive-guidance/latest/hexagonal-architectures/best-practices.html)
