Kotlin 코드는 파일당 최상위 타입 하나와 블록 본문을 기준으로 읽기 쉽게 작성합니다.

# 코드 작성 규칙

| 규칙 | 검사 방법 |
|---|---|
| 파일당 최상위 타입은 최대 하나입니다. 타입이 있으면 파일 이름을 타입과 맞춥니다. 역할이 분명한 함수 전용 파일, sealed 부모에 중첩한 하위 타입, 파일 내부용 `private` 함수는 허용합니다. `private` 보조 타입과 `typealias`도 최상위 타입으로 세고, 테스트 파일에도 같은 기준을 씁니다. | ktlint `standard:filename`, 타입 수는 `CodeRuleTest` |
| 직접 작성하는 main·test·빌드 코드에 주석이나 KDoc을 쓰지 않습니다. 라이선스 고지와 도구가 요구하는 지시만 허용합니다. 기존 주석의 잠금·재시도·외부 계약에 관한 근거는 규칙·테스트·문서로 먼저 옮긴 뒤 지웁니다. 기존 위반은 변경하는 파일부터 줄입니다. | `CodeRuleTest`가 `.kt`와 `*.gradle.kts`를 줄 단위로 읽어 주석 토큰을 찾습니다. 한 줄·여러 줄 문자열 안은 건너뜁니다. 의미가 보존됐는지는 리뷰에서 확인합니다. |
| 본문이 있는 함수와 계산 getter는 블록으로 쓰고, 반환값은 `return`으로 명시합니다. `Unit` 함수, 본문 없는 선언, 람다의 마지막 값과 프로퍼티 초기화는 각 문법을 따릅니다. | `CodeRuleTest`(`fun` 선언의 파라미터 괄호가 닫힌 줄에서 `{`보다 먼저 `=`가 오면 위반. 여러 줄 선언도 찾음). getter는 검사하지 않으니 리뷰에서 봅니다. |
| 한 줄에 문장 하나를 둡니다. 제어문과 여러 문장을 실행하는 람다는 블록을 펼칩니다. 인자가 셋 이상이거나 같은 타입의 인자가 둘 이상인 Kotlin 호출은 명명 인자를 씁니다. 호출이 120자를 넘거나 이름 붙은 인자가 4개 이상이면 인자를 한 줄에 하나씩 나눕니다(도구가 강제하지 않으니 새 코드부터 지킵니다). Java API 호출은 위치 인자를 씁니다. 긴 SQL·JPQL은 여러 줄 문자열에서 절마다 나눕니다. | ktlint `standard:no-semi`, 나머지는 리뷰 |
| 한 줄은 120자까지 씁니다. | ktlint `standard:max-line-length` |
| 생성자·함수·`data class`·`enum`의 선언은 파라미터가 4개 이상이거나 한 줄이 120자를 넘을 때만 한 줄에 하나씩 쓰고 끝에 쉼표를 둡니다. 그보다 적고 한 줄에 들어가면 `data class OrderUnit(val id: Long, val price: Long)`처럼 한 줄에 씁니다. | ktlint `standard:class-signature`·`standard:function-signature`(`.editorconfig`의 `force_multiline_when_parameter_count_greater_or_equal_than = 4`) |
| 패키지 세그먼트는 모두 소문자로 쓰고 소스 경로와 일치시킵니다. `@Configuration` 클래스는 `XxxConfig`, `@ConfigurationProperties` 클래스는 `XxxProperties`로 짓습니다. 위치는 [배치표](dto.md)를 따릅니다. | ktlint `standard:package-name`(소문자), `ArchitectureTest`(설정 접미사), 소스 경로와의 일치는 리뷰 |
| 이름을 줄이지 않습니다. 타입·함수·변수·파라미터·람다 인자·상수·파일 이름 모두 해당합니다. 한두 글자 이름(`r`·`o`·`a`·`u`·`c`·`e`·`rs`)과 줄임말(`req`·`res`·`ts`·`seq`·`qty`·`cnt`·`msg`·`tpl`·`idem`·`repo`·`svc`·`cfg`) 대신 `request`·`resultSet`·`timestamp`·`sequence`·`quantity` 등 역할을 드러내는 이름을 씁니다. `id`와 줄임말이 아닌 두 글자 영어 낱말(`to`·`at`·`by`·`in`·`of`·`on`·`up`)만 허용합니다. `url`·`uri`·`http`·`json`·`jwt`·`api`·`pg`처럼 굳은 말은 이름의 일부로 쓸 수 있습니다. 람다의 `it`은 한 줄짜리 짧은 람다에서만 쓰고, 그 밖에는 인자에 이름을 붙입니다. 함수는 책임이 달라지는 지점에서 나눕니다. | `CodeRuleTest`(한두 글자 이름), 줄임말은 리뷰 |
| 주입받는 의존성의 필드·파라미터 이름은 타입 이름을 끝까지 camelCase로 씁니다. `getOrderService: GetOrderService`, `templateRepository: TemplateRepository`처럼 쓰고 호출도 `getOrderService(query)`입니다. `getOrder`·`templates`·`log`처럼 줄이지 않습니다. 테스트의 `@Autowired lateinit var`도 같습니다. | `CodeRuleTest`(Service·Repository·Handler·Port·Gateway·Publisher·Adapter·Policy·Sender·Lock 접미어 타입). 한 줄에 쓴 `val`·`lateinit var`(nullable 포함)만 보니 패키지를 붙인 타입, 제네릭, 타입을 적지 않은 선언(`mockk<…>()`), 줄을 나눈 타입은 리뷰 |
| 함수 이름은 하는 일만 드러냅니다. 조건을 읊는 `tryXxx`(`tryAcquire`만 허용)·`xxxIfYyy`·`xxxWithoutYyy`·`forgetXxx`·`executeFreshXxx` 대신 `resumeAcceptIfNotRecorded` → `resumeAccept`처럼 동작만 이름에 씁니다. | `CodeRuleTest`(이름 패턴) |
| main 코드는 `runCatching` 대신 예외를 경계에서 `try`/`catch`로 잡고 로그를 남깁니다. 모양이 정해진 JSON은 `Map<String, Any>` 대신 타입 있는 클래스로 다룹니다. `@Modifying`에는 `flushAutomatically`·`clearAutomatically`를 붙이지 않고, 필요한 `flush`·`clear`는 [영속성 규칙](architecture.md#트랜잭션과-영속성)대로 직접 부릅니다. | `CodeRuleTest`(main 소스만) |
| 값과 컬렉션은 불변을 기본으로 합니다. 정해진 값은 `enum`, 닫힌 결과 계층은 `sealed`를 사용합니다. 생성자로 의존성을 주입합니다. 테스트 기반 클래스에서는 필드 주입을 허용합니다. main은 null 가능성을 타입과 분기로 처리합니다. | `ArchitectureTest`(main의 `@Autowired`·`@Value` 필드 주입, domain의 비정적 필드가 final인지), 컴파일, 리뷰. setter 주입, `val`이 가리키는 가변 컬렉션, `var … by …` 위임 필드는 검사가 못 보니 리뷰 |

`.editorconfig`의 `ktlint_standard_function-expression-body = disabled`는 포매터가 블록 본문을 표현식 본문으로 바꾸지 않게 하므로 유지합니다. Spotless는 `type`이 `kotlin`으로 시작하는 모듈의 `src/**/*.kt`에 적용되고, 루트 `build.gradle.kts`·`settings.gradle.kts`는 포맷 검사 밖입니다(주석과 의존성 좌표 문자열은 `CodeRuleTest`가 봅니다).

서식 기준의 원본은 `.editorconfig`와 Spotless(ktlint)입니다. IDE 포매터가 아니라 `./gradlew spotlessApply`의 결과가 기준이고, 호출부에서 이름 붙은 인자 4개 이상을 한 줄에 하나씩 나누는 규칙은 도구가 강제하지 않아 리뷰가 봅니다.

함수 길이·복잡도·중첩·인자 수는 detekt(`config/detekt/detekt.yml`)가 `type`이 `kotlin`으로 시작하는 모듈의 main·test에 적용합니다. `./gradlew detekt`로 실행하며 `test`·`e2eTest`만 돌리면 검사하지 않습니다. 기존 위반은 `config/detekt/baseline/`에 있습니다. baseline은 **새 위반 ID**를 막을 뿐 baseline에 오른 선언이 더 나빠지는 것(긴 함수에 줄을 더 얹는 일)은 막지 못하니 리뷰가 보고, baseline에 항목을 새로 넣는 변경도 리뷰 대상입니다. `SwallowedException`은 예외 변수 이름만 바꿔도 통과해서 꺼 두었습니다(`EmptyCatchBlock`은 유지). 예외 번역·재시도의 의미는 테스트와 리뷰가 봅니다.

## ID와 상수

| 규칙 | 검사 방법 |
|---|---|
| 저장소의 자동 증가 행 ID는 DB가 발급합니다. 외부에서 같은 작업을 식별하는 명령 ID·멱등키는 의도를 최초 기록할 때 만들거나 업무 식별자에서 파생합니다. PG 재시도에는 저장한 키와 요청의 의미를 그대로 사용합니다. 메시지 재전송은 [메시지 계약](dto.md#메시지-계약)을 따릅니다. | 재시도 통합 테스트, 리뷰 |
| 임대 토큰은 작업을 집을 때마다 새로 발급합니다. 처리 결과는 현재 토큰이 일치할 때 기록합니다. | 임대 만료 후 이전 작업자의 결과를 무시하는 통합 테스트 |
| 업무 상수와 enum은 소유 타입 가까이에 둡니다. 조정할 값은 `XxxProperties`에 둡니다. 토픽 이름은 생산·소비 경계의 설정이나 상수에서 관리하고 계약 테스트로 양쪽 이름을 대조합니다. 별도 공유 모듈이나 래퍼가 필요한지는 리뷰에서 판단합니다. | 컴파일, 토픽 계약 테스트, 리뷰 |
