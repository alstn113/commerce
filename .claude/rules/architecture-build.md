---
paths:
  - "**/build.gradle.kts"
  - "**/gradle.properties"
  - "settings.gradle.kts"
  - "gradle/libs.versions.toml"
---

새 모듈은 `settings.gradle.kts`에 `include` 한 줄과 모듈 `gradle.properties`의 `type=`으로 추가하고, 의존성은 `gradle/libs.versions.toml`에 둡니다.

# 빌드 type

모듈 구성은 [LINE build-recipe-plugin](https://github.com/line/gradle-multi-project-support)으로 합니다. `settings.gradle.kts`에 `include(":services:order:core")`를 한 줄에 하나씩 쓰고 각 모듈의 `gradle.properties`에 `type=`을 둡니다. 루트 `build.gradle.kts`가 `configureByTypePrefix("kotlin")`과 `configureByTypeHaving("조각")`으로 의존성과 플러그인을 붙입니다(type을 `-`로 나눈 조각). 의존성 좌표는 모두 `gradle/libs.versions.toml`에 두고, 빌드 스크립트에 `"group:artifact"` 문자열을 쓰지 않습니다(`CodeRuleTest`).

| 조각 | 붙는 것 |
|---|---|
| `kotlin` | Kotlin·JDK 25, Boot BOM, Spotless, detekt, kotlin-reflect, Kotest·MockK |
| `core` | spring-context·tx, SLF4J |
| `infra` | 자기 `core`, jackson-module-kotlin |
| `app` | Boot 플러그인, 자기 `core`·`infra`, webmvc, Actuator(+Prometheus 레지스트리는 런타임만), jackson-module-kotlin, `<서비스>-service.jar` |
| `jpa` | data-jpa(JDBC 포함), Flyway(+MySQL 드라이버), Querydsl(KSP), JPA·allopen 플러그인. DB가 없는 모듈에는 붙이지 않습니다. |
| `gateway` | Boot 플러그인, Spring Cloud BOM(`2025.1.5`, Boot 4.0·4.1 지원 열차), Gateway Server WebFlux·LoadBalancer 스타터, reactive Redis, Actuator(+Prometheus 레지스트리), `gateway-service.jar`. `app`과 달리 core·infra를 붙이지 않습니다. |
| `jdbc` `kafka` `redis` `resilience` `security` `validation` `restclient` | 각 스타터(Resilience4j, OAuth2 리소스 서버) |
| `opensearch` | opensearch-java(Apache HttpClient 5 전송, Jackson 3 매퍼) |
| `caffeine` | Caffeine(Boot BOM이 버전을 정함) |
| `metrics` | micrometer-core(`MeterBinder`를 두는 infra용) |
| `systemtest` | 서비스 전체와 Testcontainers·ArchUnit·Prometheus 레지스트리(`scrape()`용), `e2eTest` 작업(gateway bootJar에 의존) |

조각은 그 모듈이 컴파일에 쓰는 것만 붙입니다. app이 런타임에만 필요한 Flyway·Redis·Resilience4j는 infra에서 따라옵니다. 모듈별 type은 각 `gradle.properties`가 원본이고, `./gradlew allProjectReport`로 모듈마다 붙은 조각을 봅니다.
