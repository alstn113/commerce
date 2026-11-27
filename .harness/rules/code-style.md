# 코드 작성 규칙

[Kotlin 코딩 컨벤션](https://kotlinlang.org/docs/coding-conventions.html)을 따르고, ktlint(`./gradlew spotlessApply`)가 모양을 맞춥니다. 아래는 ktlint가 못 잡는 것입니다.

## 한 파일에 한 타입

- 파일 하나에 최상위 타입(class·interface·object·enum·typealias) 하나입니다. 파일 이름은 그 타입 이름입니다.
- 예외는 둘입니다. sealed 계층의 하위 타입은 부모 안에 중첩합니다. 그 파일에서만 쓰는 `private` 확장 함수는 같은 파일에 둡니다.
- 「`*Ports.kt`」「`*Services.kt`」「`Support.kt`」처럼 여러 타입을 모은 파일을 만들지 않습니다.

## 주석 금지

- 코드(main·test·빌드 스크립트)에 주석을 쓰지 않습니다. KDoc도 쓰지 않습니다.
- 설명이 필요하면 이름을 바꾸거나, 함수로 뽑거나, 타입으로 막습니다. 그래도 남는 이유는 커밋 메시지와 문서(`굿폰-재설계/`)에 씁니다.
- 테스트 이름은 한국어 문장(`` `재고가 없으면 주문을 거절한다`() ``)으로 써서 설명을 대신합니다.

## 줄여 쓰지 않기

- 이름을 줄이지 않습니다. `o`·`a`·`u`·`c`·`r`·`rs`·`req`·`res`·`cnt`·`tmp` 대신 `order`·`attempt`·`usage`·`command`·`resultSet`·`request`·`response`·`count`를 씁니다.
- 람다의 `it`은 한 줄짜리 짧은 람다에서만 씁니다. 람다가 두 줄 이상이거나 중첩되면 이름을 붙입니다.
- 매직 넘버·문자열은 이름 있는 상수나 enum으로 둡니다.
- 설정 클래스 이름은 `XxxConfig`(`@Configuration`), 설정 값 묶음은 `XxxProperties`(`@ConfigurationProperties`)입니다. `XxxConfiguration`·`XxxProps`·`XxxConf`·`XxxSettings`를 쓰지 않습니다.

## 블록을 펼친다

- 한 줄에 문장 하나입니다. `;`로 문장을 잇지 않습니다.
- `if`·`when`·`for`·람다의 본문이 문장이면 `{ }`로 감싸고 줄을 바꿉니다. `if (x) { a(); b() }`를 한 줄에 쓰지 않습니다.
- **함수는 표현식 본문(`fun f() = ...`)을 쓰지 않고 블록 본문 + `return`으로 씁니다.** 한 줄짜리도 같습니다. 무엇을 돌려주는지 `return`을 보고 바로 찾게 하려는 것입니다.

  ```kotlin
  // 쓰지 않음
  fun total(): Long = lines.sumOf { it.amount }

  // 씀
  fun total(): Long {
      return lines.sumOf { line -> line.amount }
  }
  ```

- 프로퍼티 getter(`val total get() = ...`)도 같습니다. 계산이면 블록 getter나 함수로 씁니다.
- 인자가 셋 이상이거나 같은 타입이 둘 이상이면 이름 붙인 인자로, 한 줄에 하나씩 씁니다.
- 긴 SQL·JPQL은 `"""` 블록으로 절마다 줄을 바꿉니다.
- 한 줄은 120자 안입니다.

## 객체지향

- 상태와 그 상태를 바꾸는 규칙은 같은 객체에 둡니다. Service가 필드를 꺼내 판단하지 않고 도메인 객체에 묻습니다(`order.cancel(now)`).
- 기본은 불변입니다. `val`, `data class`, 읽기 전용 컬렉션을 쓰고, 바꿀 때는 새 값을 돌려줍니다. JPA 엔티티만 예외입니다.
- 변형이 정해진 결과는 `sealed interface`, 정해진 값은 `enum`으로 둡니다. 문자열·`Map<String, Any?>`로 결과를 나르지 않습니다.
- 의존은 생성자 주입입니다. `lateinit`·필드 주입은 테스트 기반 클래스에서만 씁니다.
- 함수 하나는 일 하나입니다. 줄 수로 자르지 않고 일로 자릅니다.
- 구현이 하나뿐인 인터페이스·팩토리·래퍼를 만들지 않습니다. 나가는 포트(`application/port/`)만 예외입니다.
- main에서 `!!`를 쓰지 않습니다. null이 될 수 없으면 타입으로 막고, 될 수 있으면 처리합니다.
- `require`·`check`는 프로그래밍 오류에만 씁니다([`exception`](exception.md)).

## 영속성(JPA + Querydsl)

- 엔티티는 `infra/persistence/entity/`의 `XxxEntity`이고 domain 모델과 따로 둡니다. 변환은 엔티티의 `toDomain()`과 `XxxEntity.from(domain)`입니다.
- Spring Data 인터페이스는 `infra/persistence/repository/XxxJpaRepository`, 동적·조건부 쿼리는 Querydsl(`JPAQueryFactory`)로 같은 폴더의 `XxxQueryRepository`에 씁니다.
- port 구현은 `infra/persistence/XxxPersistenceAdapter`이고 port 하나에 하나입니다.
- 동시성이 걸린 갱신(재고 차감, 발급 수 증가)은 조건부 UPDATE(`update ... where stock >= :n`)나 비관 잠금(`@Lock(PESSIMISTIC_WRITE)`)으로 씁니다. 읽고 고쳐 쓰는(read-modify-write) 코드로 바꾸지 않습니다.
- MySQL 전용 문법(`ON DUPLICATE KEY`, `SKIP LOCKED`, `GET_LOCK`)이 꼭 필요할 때만 네이티브 쿼리를 씁니다.
- 스키마는 Flyway가 만들고 Hibernate는 검증만 합니다(`ddl-auto: validate`).
