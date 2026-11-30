---
status: accepted
date: 2026-12-01
---

# 0011. 서비스를 boot·app으로 더 쪼개지 않고 core·infra·app에 ArchUnit으로 방향을 막는다

[← ADR 목록](../adr/) · [아키텍처 규칙: 서비스와 모듈 →](../../.claude/rules/architecture.md#서비스와-모듈)

> **결론:** 서비스마다 `app`을 「boot(진입점·조립, 전부에 의존)」와 「app(presentation, core에만 의존)」으로 나누지 않고 지금의 `core`·`infra`·`app` 세 모듈에 ArchUnit 계층 규칙을 둡니다. 막으려던 presentation → infra 위반은 서비스 6개 중 order의 개발용 컨트롤러 1개뿐이었고, 이번에 core 인터페이스로 풀어 **동결 7줄을 지우고 계층 규칙을 동결 없는 엄격한 규칙으로** 바꿨습니다. 쪼개면 얻는 것은 같은 규칙을 컴파일러가 한 번 더 막는 것뿐인데, 값은 모듈 6개와 풀 컨텍스트 시험 119개의 이동입니다. 실행 jar가 서비스당 둘 이상 필요해지면 다시 봅니다(끝의 조건).

## 배경과 문제 (Context and Problem Statement)

- 서비스마다 `core`(domain·application), `infra`, `app`(Spring Boot 진입점·조립 설정·presentation) 세 모듈입니다. `app`은 `core`와 `infra` 둘 다에 `implementation`으로 의존하므로(`commerce.app`) presentation이 infra 클래스를 컴파일 때 그냥 쓸 수 있고, 이를 막는 것은 `ArchitectureTest`의 계층 규칙입니다.
- 질문: 진입점·조립만 `boot`로 떼고 presentation(컨트롤러·Kafka 소비자·스케줄러)을 `app`에 두어 core에만 의존시키면, 이 의존을 컴파일에서 끊을 수 있다. 그렇게 할 값어치가 있나.
- 전제는 트래픽이 큰 커머스 운영을 AWS에 놓는다는 학습용 가정이고([트래픽 가정](../traffic-assumptions.md)), 기준은 실무 관행·과설계 금지·이미 있는 방어선입니다.

### 지금 상태 (2026-12-01, `b30e96bd` 기준 측정)

모듈은 프로젝트 21개입니다(서비스 6개 × 3 + gateway `app` 1 + `tests` 2).

**`app` 모듈 main 클래스 255개의 역할** (`.kt` 파일 수, 최상위 타입 하나씩):

| 서비스 | presentation/api | consumer | scheduler | 요청·응답 DTO | config | 진입점 | 합 |
|---|---|---|---|---|---|---|---|
| order | 17 | 1 | 11 | 56 | 15 | 1 | 101 |
| coupon | 11 | 2 | 2 | 15 | 14 | 1 | 45 |
| notification | 4 | 1 | 1 | 3 | 7 | 1 | 17 |
| user | 8 | 0 | 0 | 6 | 8 | 1 | 23 |
| catalog | 6 | 2 | 4 | 9 | 16 | 1 | 38 |
| display | 8 | 0 | 1 | 15 | 6 | 1 | 31 |
| **합** | 54 | 6 | 19 | 104 | 66 | 6 | 255 |

(`presentation/api`는 컨트롤러 외에 예외 처리기·`CurrentUserId` 같은 보조 클래스를 포함합니다.)

**`app`이 infra 클래스를 직접 쓰는 곳**:

- presentation → infra: **1개 클래스** — order `DevController`가 `FakeTossPayments`를 직접 받았습니다(ArchUnit 동결 저장소 7줄: 생성자 인자 1·필드 1·메서드 호출 5). 나머지 5개 서비스는 0입니다. 이 컨트롤러는 `@Profile("(local | test) & …")`라 운영 프로필에는 빈이 없습니다.
- 조립(config) → infra: config 66개 중 **8개**. 토픽 이름 상수 3(order·coupon `KafkaTopicConfig`, coupon `IssueRequestKafkaConfig`), infra의 설정 속성 클래스 1(catalog `IndexingConfig`), 어댑터를 직접 만드는 곳 4(`OrderConfig`의 `RestCouponClient`·`FakeTossPayments`, `NotificationConfig`, `UserConfig`, `DisplayConfig`).
- 반대로 presentation → config: 역할 애너테이션 `WorkerOnly` 22곳·`ApiOnly` 15곳, `OpenApiConfig` 16곳, `SecurityConfig` 5곳, Kafka 설정 상수 몇 곳을 import합니다. 그래서 `config` 패키지는 「presentation이 쓰는 것」과 「조립만 하는 것」이 한 패키지에 섞여 있습니다.

**`app`의 시험**: 186개 파일 중 `XxxIntegrationTest`를 상속하는 풀 컨텍스트 시험이 **119개**(order 61·catalog 17·coupon 13·display 13·notification 10·user 5)이고 infra 클래스를 직접 import하는 시험이 20개입니다(`FaultyTossPayments`처럼 infra 클래스를 상속한 시험 도우미 포함). 풀 컨텍스트 시험이 `app`에 있는 이유는 core·infra·presentation을 모두 볼 수 있는 모듈이 `app`뿐이기 때문입니다.

**경로 참조**: `services/*/app`·`:services:*:app`를 적은 줄이 문서·부하 스크립트·시험·빌드 스크립트에 50줄 있습니다.

### 이미 있는 방어선

1. Gradle 모듈 의존: `core`는 JPA·Jackson·Kafka·Redis·웹 라이브러리에 의존하지 못하고, `app`은 영속성·Redis 라이브러리에 의존하지 못하며, `infra`는 웹 의존이 없습니다([아키텍처](../../.claude/rules/architecture.md#서비스와-모듈)). infra가 쓰는 라이브러리는 `implementation`이라 `app` 컴파일 클래스패스에 보이지 않습니다(Gradle `java-library` 문서의 `implementation` 설명, 아래 출처 3).
2. `ArchitectureTest`의 계층 규칙: 바이트코드의 실제 타입 의존(생성자 인자·필드·메서드 호출)을 보고 「domain ← application ← infra·presentation, infra·presentation은 아무도 접근 못 함」을 확인합니다. `app`·`infra`가 서로를 직접 참조하면 실패합니다.
3. `ArchitectureTest`의 모듈 배치 규칙: 클래스의 패키지 계층(domain·application → core, infra → infra, 나머지 → app)과 모듈이 같아야 합니다.
4. 커밋 전 `./gradlew spotlessCheck detekt test e2eTest`가 통과해야 한다는 규칙이고 `test`가 `:tests:system:test`를 포함합니다. 계층 규칙을 포함한 `ArchitectureTest` 51개는 클래스가 컴파일된 뒤 6.3초(노트북 1대, 1회 측정)입니다.

## 결정 기준 (Decision Drivers)

- presentation → infra를 사람이 우연히 넣을 수 있는 길을 줄일 것(경고가 아니라 실패로)
- 이미 있는 방어선과 겹치는 만큼은 비용을 치르지 않을 것(과설계 금지)
- 지금 팀·서비스 규모(서비스 6개, 한 사람)에서 모듈 수와 시험 이동이 이득보다 크지 않을 것
- 나중에 실행 단위가 늘면 고칠 수 있는 길을 막지 않을 것

## 고려한 선택지 (Considered Options)

- **A. 지금 모양을 유지하고 ArchUnit으로 막는다**(core·infra·app). 위반 1개를 먼저 고친다.
- **B. 서비스마다 boot·app을 나눈다.** boot는 진입점·조립 설정·풀 컨텍스트 시험을 갖고 core·infra·app에 의존하고, app은 presentation만 갖고 core에만 의존한다.
- **C. 헥사고날 다중 모듈**(domain·application·adapter-in-web·adapter-out-persistence·bootstrap 같은 모양). 계층과 어댑터 종류마다 모듈을 둔다.
- **D. `app`이 infra를 `runtimeOnly`로만 의존한다.** 진입점은 `app`에 두되 컴파일 클래스패스에서 infra를 뺀다. 조립 설정 8개는 infra 소유의 `@Configuration`으로 옮긴다.
- **E. Spring Modulith식 패키지 모듈 검증.**

## 결정 (Decision Outcome)

고른 선택지: "A". 이유 셋:

1. **막으려는 위반이 거의 없고 이미 막혀 있습니다.** presentation → infra는 6개 서비스 중 개발용 컨트롤러 1개였고, 그것도 core 인터페이스로 풀어 0이 됐습니다. 계층 규칙은 같은 의존을 시험으로 이미 막고 커밋 전 게이트에 들어 있어서, B가 더하는 것은 「IDE·컴파일에서 몇 분 일찍 알게 됨」 정도입니다.
2. **B를 해도 ArchUnit은 못 뺍니다.** 서비스 안 도메인 방향·도메인 순환·Service 주입 금지·`@Transactional` 배치처럼 모듈 경계로 표현할 수 없는 규칙이 더 많습니다. 규칙 시험은 그대로 두고 컴파일 방어만 하나 늘리는 셈입니다.
3. **값이 얻는 것보다 큽니다** `[판단]`(구현해 측정한 값이 아니라 위 측정에서 센 값): 모듈 +6(21 → 27), 풀 컨텍스트 시험 119개와 시험 도우미(`TestBeans`·`Faulty*` 등)를 boot로 이동, `config` 패키지를 presentation 쪽과 조립 쪽으로 가르기(역할 애너테이션·`OpenApiConfig` 상수를 presentation 모듈에 두어야 해서 같은 패키지 이름이 두 모듈에 걸침), `commerce.app` convention 둘로 분리, `commerce.systemtest`의 앱 탐색(이름이 `app`인 모듈)·e2e 시스템 속성·`ArchitectureTest`의 모듈 셋 규칙과 경로 패턴·detekt 기준선 경로·경로 참조 50줄 수정. boot 모듈에 들어갈 main 코드는 진입점 1 + 조립 설정 몇 개라 Gradle 문서가 말하는 「클래스 한둘뿐인 프로젝트」에 가깝습니다(출처 4).

함께 한 일: order `DevController`가 `FakeTossPayments`를 직접 받던 것을, `core`의 `payment/application/DevPaymentGatewayControl` 인터페이스(인증·결함 주입·대기 결함·취소 금액·승인 호출 수 5개)로 받게 했습니다. `FakeTossPayments`가 이 인터페이스를 구현하고 빈은 그대로 `OrderConfig`가 `local`·`test`에서만 만듭니다. 동결 저장소의 계층 규칙 줄 7개와 `stored.rules`의 그 규칙 항목을 지우고, 계층 규칙은 `FreezingArchRule` 없이 엄격하게 확인합니다(순환 규칙의 동결 저장소는 원래 비어 있습니다).

### 결과 (Consequences)

- 좋은 점: 계층 규칙에 예외가 0개입니다. 모듈 수·시험 위치·조립 위치(`app` 한 곳)가 그대로여서 변경 범위가 컨트롤러 1개, 인터페이스 1개, 구현 1개, 시험 규칙 1개로 끝났습니다. 새 위반은 동결 줄을 늘려 숨길 수 없고 바로 실패합니다.
- 나쁜 점:
  - presentation이 infra 클래스를 import해도 컴파일은 되고 `:tests:system:test`(커밋 전 게이트, CI)에서 처음 실패합니다. 규칙 시험이 꺼지거나 제외되면 막는 것이 없습니다.
  - core에 개발용 인터페이스가 하나 생겼습니다. 운영 core에도 들어 있지만 구현은 `local`·`test` 프로필 빈뿐이고 컨트롤러도 운영 프로필에는 없습니다.
  - 컴파일 시점 차단을 못 얻어 IDE에서는 위반이 바로 보이지 않습니다.
- 재지 않은 것: B를 실제로 구현했을 때의 증분·전체 빌드 시간, 시험 이동 뒤 CI 시간. 위 값은 센 값이고 시간은 추정하지 않았습니다.

### 확인 방법 (Confirmation)

`./gradlew :tests:system:test --tests '*ArchitectureTest*'`의 「domain·application·infra·presentation 의존 방향을 지킨다」(이제 동결 없음), 개발용 컨트롤러는 `DevControllerApiTest`(실제 컨테이너로 `/dev/toss/*`가 가짜 PG를 조종하는지)와 `DevControllerProfileTest`(프로필별 빈 등록)입니다. 측정 조건은 노트북 1대, Docker 컨테이너(MySQL·Kafka)입니다.

## 선택지별 장단점 (Pros and Cons of the Options)

### A. core·infra·app + ArchUnit (고름)

- 좋음: 변경이 작고, 규칙 시험이 모듈로 못 막는 규칙까지 한 곳에서 막으며, 풀 컨텍스트 시험이 `app`에 그대로 있습니다. 공개 자료의 보통 모양과도 같습니다: 우아한형제들은 실행 가능한 어플리케이션 모듈이 도메인·내부 모듈을 `implementation`으로 조립합니다(출처 1). AWS 규범 지침의 헥사고날 권장도 entrypoints·domain·adapters 세 갈래이고 진입점·조립을 따로 떼라는 말이 없습니다(출처 7).
- 나쁨: 컴파일러가 막지 않고 시험이 막습니다.

### B. boot·app 분리

- 좋음: presentation → infra가 컴파일 오류가 됩니다. 조립이 모듈 하나로 모입니다.
- 나쁨: 위 이유 3의 비용 전부. 풀 컨텍스트 시험이 boot로 가면 `app`에는 컨트롤러 단위 시험만 남아 시험 위치 기준이 바뀝니다. 여기어때 기술블로그도 모듈을 너무 잘게 쪼개 한 기능을 고치는 데 여러 모듈을 건드리는 함정을 단점으로 꼽습니다(출처 5). Gradle 문서는 대체로 프로젝트를 더 많이 두라고 하지만 클래스 한둘뿐인 프로젝트는 역효과라고 합니다(출처 4).

### C. 헥사고날 다중 모듈

- 좋음: 어댑터 종류마다 라이브러리 의존을 따로 줄 수 있고(웹 어댑터에만 webmvc, 영속성 어댑터에만 JPA), 모듈 방향이 가장 엄격합니다.
- 나쁨: 서비스마다 모듈이 5개 이상이 되어 지금 21개가 30개를 넘습니다 `[판단]`. 우리는 이미 infra 안에서 패키지로 어댑터를 나누고 라이브러리 차단을 모듈 3개로 하고 있어서 추가로 얻는 것이 적습니다. AWS 규범 지침의 예시도 폴더 세 갈래입니다(출처 7).

### D. app → infra `runtimeOnly`

- 좋음: 모듈을 늘리지 않고 컴파일에서 끊습니다. 토스 기술블로그가 main이 있는 application 모듈이 db 모듈에 `runtimeOnly`로 의존해 컴파일 때는 저장소 세부를 참조하지 않게 하는 예를 보여 줍니다(출처 2). 시험은 `testImplementation`으로 infra를 계속 쓸 수 있어 이동이 없습니다.
- 나쁨: 조립 설정 8개가 infra 타입을 쓰므로 어댑터 생성 4곳을 infra 소유 `@Configuration`으로 옮기고, 그 설정이 읽는 속성(`CommerceProperties`의 쿠폰 주소 등)과 토픽 이름 상수 3곳, 속성 클래스 1곳의 소유도 다시 정해야 합니다. 지금 얻는 것이 적어 미뤘고, 조건이 오면 **B보다 먼저** 합니다.

### E. Spring Modulith식 패키지 모듈 검증

- 좋음: 모듈을 패키지로 정의하고 순환·내부 패키지 접근·허용 의존을 `verify()`로 확인합니다(출처 6).
- 나쁨: 우리 모듈은 이미 서비스(Gradle)와 계층(Gradle·ArchUnit)으로 나뉘어 있고 서비스 안 도메인 방향도 ArchUnit이 봅니다. 같은 검증을 다른 도구로 하나 더 두는 것이라 넣지 않았습니다. 이 방식도 컴파일러가 아니라 모델 검증이 막는다는 점은 같습니다(출처 6의 설명).

## 한계와 더 볼 것 (More Information)

다시 볼 조건(하나라도 오면 order 하나부터 D를 먼저 해 보고, 그래도 모자라면 B):

1. **계층 규칙에 동결이나 제외를 다시 넣어야 하는 위반이 생길 때.** 한 번은 인터페이스로 풀 수 있지만 반복되면 시험이 아니라 구조로 막아야 한다는 신호입니다.
2. **한 서비스에서 실행 jar를 둘 이상 만들어야 할 때.** 지금은 api·worker를 같은 jar의 프로필로 나눕니다([아키텍처 규칙: api·worker](../../.claude/rules/architecture-edge.md)). 둘을 다른 이미지로 나누거나, 같은 core·infra로 배치·관리 도구 jar를 더 낼 때는 진입점·조립이 실행 단위마다 필요해서 boot를 따로 두는 쪽이 자연스럽습니다.
3. **presentation 담당과 infra 담당이 나뉘어 서로의 코드를 보지 않게 소유를 가를 만큼 팀이 커질 때** `[가정]`(지금은 한 사람).

출처(2026-12-01에 직접 열어 읽은 것만):

1. [우아한형제들 — 멀티모듈 설계 이야기 with Spring, Gradle](https://techblog.woowahan.com/2637/): 독립·공통·도메인·내부·어플리케이션 모듈 계층, 어플리케이션 모듈이 하위를 조립, 애플리케이션 계층은 `implementation`.
2. [토스 — 테스트 의존성 관리로 높은 품질의 테스트 코드 유지하기](https://toss.tech/article/how-to-manage-test-dependency-in-gradle): application의 `runtimeOnly` db 의존. 글의 주제는 시험 의존성이라 모듈 분리 비교는 아닙니다.
3. [Gradle — The Java Library Plugin](https://docs.gradle.org/current/userguide/java_library_plugin.html): `implementation`은 소비자의 컴파일 클래스패스에 노출되지 않고 `api`보다 권장됩니다.
4. [Gradle — Best Practices for Structuring Builds](https://docs.gradle.org/current/userguide/best_practices_structuring_builds.html): 일찍 자연스러운 경계로 나누고 더 많은 프로젝트 쪽을 권하지만 클래스 한둘뿐인 프로젝트는 역효과.
5. [여기어때 기술블로그 — 멀티모듈 프로젝트, 왜 그리고 어떻게 해야 할까?](https://techblog.gccompany.co.kr/%EB%A9%80%ED%8B%B0%EB%AA%A8%EB%93%88-%ED%94%84%EB%A1%9C%EC%A0%9D%ED%8A%B8-%EC%99%9C-%EA%B7%B8%EB%A6%AC%EA%B3%A0-%EC%96%B4%EB%96%BB%EA%B2%8C-%ED%95%B4%EC%95%BC-%ED%95%A0%EA%B9%8C-15be2b6733b8)(2025-10-14): api → app → domain ← infra 방향, 과도한 모듈화의 함정, 한 번에 나누지 말 것, 통합 시험은 별도 모듈. WebFetch가 403이라 ego lite로 읽었습니다. 예시의 api 모듈 의존에는 infra가 보이지 않고 infra가 런타임에 어떻게 붙는지는 글에 없습니다.
6. [Spring Modulith — Fundamentals](https://docs.spring.io/spring-modulith/reference/fundamentals.html)·[Verification](https://docs.spring.io/spring-modulith/reference/verification.html): 패키지 기반 모듈, `verify()`의 세 규칙. 컴파일러가 막지 못하는 참조를 모델 검증으로 막는다는 설명.
7. [AWS 규범 지침 — Hexagonal architectures: Best practices](https://docs.aws.amazon.com/prescriptive-guidance/latest/hexagonal-architectures/best-practices.html): entrypoints·domain·adapters 세 갈래 구조 권장.

검색에서 나왔지만 근거로 쓰지 않은 것: 개인 블로그(velog·tistory 등)의 bootstrap 모듈 예시, Netflix 기술블로그 헥사고날 글(검색에는 2차 요약만 나오고 원문은 열지 않음).

코드 위치: `services/order/core/src/main/kotlin/com/commerce/order/payment/application/DevPaymentGatewayControl.kt`, `services/order/infra/.../tosspayments/FakeTossPayments.kt`, `services/order/app/.../presentation/api/DevController.kt`, `tests/system/src/test/kotlin/com/commerce/system/support/ArchitectureTest.kt`.
