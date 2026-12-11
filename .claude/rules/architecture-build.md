---
paths:
  - "**/build.gradle.kts"
  - "build-logic/**"
  - "settings.gradle.kts"
  - "gradle/libs.versions.toml"
---

새 모듈은 `settings.gradle.kts`에 `include` 한 줄과 모듈의 `build.gradle.kts`(convention plugin 한두 개 + 그 모듈이 쓰는 의존성)로 추가하고, 의존성 좌표는 `gradle/libs.versions.toml`에 둡니다.

# 빌드 구성: convention plugin

공통 빌드 설정은 `build-logic/`(included build)의 convention plugin으로 둡니다. Gradle 공식 권장 방식입니다(`allprojects`·`subprojects`처럼 루트에서 주입하지 않음). 루트 `settings.gradle.kts`의 `pluginManagement { includeBuild("build-logic") }`가 플러그인을 불러오고, 루트 `build.gradle.kts`는 없습니다. 각 모듈의 `build.gradle.kts`가 `plugins { id("commerce.infra") }`처럼 자기 종류를 적용하고, 쓰는 라이브러리를 `implementation(libs.…)`으로 직접 적습니다. 그래서 모듈 파일만 열면 그 모듈의 의존이 보입니다. 의존성 좌표는 모두 버전 카탈로그에 두고, 빌드 스크립트에 `"group:artifact"` 문자열을 쓰지 않습니다(`CodeRuleTest`).

| convention plugin (`build-logic/src/main/kotlin/`) | 붙는 것 |
|---|---|
| `commerce.kotlin` | Kotlin·JDK 25, Boot BOM, Spotless, detekt, kotlin-reflect, Kotest·MockK, 시험 공통 시스템 속성 |
| `commerce.core` | `commerce.kotlin` + spring-context·tx, SLF4J |
| `commerce.infra` | `commerce.kotlin` + 같은 서비스의 `core`, jackson-module-kotlin |
| `commerce.app` | 서비스의 `boot` 모듈이 씀. `commerce.kotlin` + Boot 플러그인, 같은 서비스의 `core`·`infra`, webmvc, Actuator(+Prometheus 레지스트리는 런타임만), jackson-module-kotlin, `<서비스>-service.jar` |
| `commerce.jpa` | infra에 더해 적용: data-jpa(JDBC 포함), Flyway(+MySQL 드라이버), JPA·allopen 플러그인. DB가 없는 모듈에는 붙이지 않습니다. |
| `commerce.querydsl` | `commerce.jpa`를 쓰는 infra 중 Querydsl(`JPAQueryFactory`·`Q…` 생성 클래스)을 쓰는 모듈에만 더해 적용: querydsl-jpa, KSP 코드 생성(order·coupon·notification). user·display는 안 씁니다(display의 조회는 `JdbcClient`). |
| `commerce.gateway` | `commerce.kotlin` + Boot 플러그인, Spring Cloud BOM(`2025.1.5`, Boot 4.0·4.1 지원 열차), Gateway Server WebFlux 스타터, reactive Redis, Actuator(+Prometheus 레지스트리), `gateway-service.jar`. `app`과 달리 core·infra를 붙이지 않습니다. |
| `commerce.integrationtest` | 통합 시험이 있는 모듈에 더해 적용: `tests:support`(컨테이너 이미지 해석·MySQL·Kafka·Valkey·OpenSearch(nori 이미지) 컨테이너·`DataCleaner`·`Http`(REST Assured)·`TestJwt`·`JwksStub`·`KafkaSupport`·`TopicReader`·`InternalService`·`StubHttpServer`·`TestClock`·`eventually`·`Contracts`(시험 fixture)·`ApiContract`(OpenAPI 계약 확인, `openapi-request-validator-core`))를 `testImplementation`으로, 시험 작업에 이미지 속성(`images.file`)·계약 위치(`contracts.directory`)·힙 1g·메서드당 제한 시간 10분 |
| `commerce.systemtest` | `commerce.kotlin` + Gradle에 등록된 서비스 전체(`:services:*:boot`에서 구하고 같은 서비스의 `core`·`infra`·`api`·`worker`를 더함, gateway 제외)의 클래스(구조·계약 시험이 읽기만 하고 앱은 띄우지 않음)와 `tests:support`, ArchUnit·JSON Schema 검증기, `e2eTest` 작업(모든 서비스 `boot`의 bootJar에 의존하고 경로를 시스템 속성 `e2e.jar.<서비스>`로 받음), 규칙 시험에 넘기는 `architecture.serviceProjectPaths`·`architecture.moduleDirectories`·`architecture.moduleClassDirectories`(모든 모듈의 `build/classes/kotlin/main`·`test`·`testFixtures`·`integrationTest`, `test` 작업이 각 모듈의 `classes`·`testClasses`와 있으면 `testFixturesClasses`·`integrationTestClasses`에 의존) |

`tests:support`는 시험 인프라 도구만 두고 `services/*`에 의존하지 않습니다(`ArchitectureTest`가 클래스 의존을, `CodeRuleTest`가 빌드 스크립트의 `project(":services…")`를 막음).

Kafka·Redis·Resilience4j·보안·검증·RestClient·OpenSearch·Caffeine·micrometer 같은 라이브러리는 convention으로 만들지 않고, 쓰는 모듈의 `build.gradle.kts`에 한 줄씩 적습니다. 모듈은 컴파일에 쓰는 것만 적습니다. boot가 런타임에만 필요한 Flyway·Redis·Resilience4j는 infra에서 따라옵니다.

- convention 스크립트의 `plugins {}`에는 버전을 쓸 수 없으므로, 외부 플러그인은 `build-logic/build.gradle.kts`가 플러그인 marker 좌표로 classpath에 올립니다. 버전은 카탈로그의 `[plugins]`가 정합니다.
- convention 스크립트 안에서는 type-safe `libs`를 쓰지 않고 `catalog.library("…")`(`build-logic/src/main/kotlin/Catalog.kt`, `VersionCatalogsExtension`)로 읽습니다. 모듈의 `build.gradle.kts`에서는 `libs.…`를 그대로 씁니다.
