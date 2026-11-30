Kotlin 코드는 파일당 최상위 타입 하나와 블록 본문을 기준으로 읽기 쉽게 작성합니다.

# 코드 작성 규칙

| 규칙 | 검사 방법 |
|---|---|
| 파일당 최상위 타입은 최대 하나이고 파일 이름을 타입과 맞춥니다. 함수 전용 파일, sealed 부모에 중첩한 하위 타입, 파일 내부용 `private` 함수는 허용합니다. `private` 보조 타입과 `typealias`도 최상위 타입으로 셉니다. 테스트 파일에도 적용합니다. | ktlint `standard:filename`, 타입 수와 이름은 `ArchitectureTest`(바이트코드라 `typealias`는 못 보므로 리뷰) |
| 직접 작성하는 main·test·빌드 코드에는 주석을 쓰지 않습니다. 이름·타입·테스트로 드러낼 수 없는 이유(잠금 순서, 외부 시스템의 직관에 어긋나는 계약, 재시도·멱등의 근거)만 줄 전체를 쓰는 `// 왜: 이유` 한 줄(Flyway SQL은 `-- 왜: 이유`)로 쓸 수 있고 파일마다 두 개까지입니다. KDoc·블록·줄 끝 주석, 주석 처리한 코드, TODO는 금지입니다. 쓰기 전에 이름·타입을 바꾸거나 규칙·테스트·문서로 옮길 수 있는지 봅니다. | `CodeRuleTest`가 `.kt`·`*.gradle.kts`·`src/main/resources/db/**/*.sql`에서 허용 형식 밖의 주석과 파일당 두 개 초과를 찾습니다(문자열 안은 건너뜀). 이유가 정말 못 드러나는지는 리뷰 |
| 본문이 있는 함수와 계산 getter는 블록으로 쓰고 반환값은 `return`으로 명시합니다. `Unit` 함수, 본문 없는 선언, 람다의 마지막 값, 프로퍼티 초기화는 각 문법을 따릅니다. | `CodeRuleTest`(`fun` 선언에서 `{`보다 `=`가 먼저 오면 위반, 여러 줄 선언 포함). getter는 리뷰 |
| 한 줄에 문장 하나를 둡니다. 제어문과 여러 문장 람다는 블록으로 펼칩니다. 인자가 셋 이상이거나 같은 타입 인자가 둘 이상인 Kotlin 호출은 명명 인자를 쓰고(Java API는 위치 인자), 호출이 120자를 넘거나 이름 붙은 인자가 4개 이상이면 한 줄에 하나씩 나눕니다. 긴 SQL·JPQL은 여러 줄 문자열에서 절마다 나눕니다. | ktlint `standard:no-semi`, 나머지는 리뷰 |
| 같은 패키지에 있는 클래스는 import하지 않습니다. 인터페이스를 `application/`으로 옮기면 같은 패키지가 되어 import가 남기 쉽습니다. | `CodeRuleTest`(파일의 `package`와 같은 패키지를 가리키는 `import`가 있으면 위반, 별칭 import는 제외) |
| 요청 본문 파라미터는 `@RequestBody @Valid request: XxxRequest` 순서로 씁니다(`@Valid`가 뒤). 쿼리·경로를 묶은 `Params`는 `@Valid params: XxxParams`입니다. | `CodeRuleTest`(`@Valid`가 `@RequestBody` 앞에 오면 위반) |
| Controller 본문은 세 단계로 나눕니다. `val command = request.toCommand()`(읽기는 `val query`), `val result = xxxService(command)`, `return XxxResponse.from(result)`. Command·Query를 Service 호출 안에서 만들거나(`xxxService(request.toCommand())`) 결과를 바로 감싸지(`XxxResponse.from(xxxService(...))`) 않고, Service 인자는 변수 하나입니다. 반환값이 없는 Service는 `val command` 다음 줄에서 부릅니다. | `CodeRuleTest`(Controller 파일의 Service 호출 줄이 변수 하나만 받고 결과를 `val`에 담는 모양이 아니면 위반) |
| 응답 객체는 `val response = RegisteredUserResponse(userId)`처럼 먼저 변수로 만들고, `ResponseEntity`는 `return ResponseEntity` 다음 줄부터 호출마다 줄을 나눠 `.status(HttpStatus.CREATED)`·`.body(response)` 순으로 씁니다(`.body`에는 변수만 넘김). 그 밖에도 점으로 이어지는 호출이 둘 이상이면 호출마다 줄을 나눕니다. | `CodeRuleTest`(Controller의 `ResponseEntity` 체인), 그 밖의 체인은 리뷰 |
| 한 줄은 120자까지입니다. | ktlint `standard:max-line-length` |
| 생성자·함수·`data class`·`enum`의 선언은 파라미터가 4개 이상이거나 120자를 넘을 때만 한 줄에 하나씩 쓰고 끝에 쉼표를 둡니다. 그보다 적고 한 줄에 들어가면 한 줄로 씁니다. | ktlint `standard:class-signature`·`function-signature`(`force_multiline_when_parameter_count_greater_or_equal_than = 4`) |
| 패키지 세그먼트는 소문자이고 소스 경로와 일치합니다. `@Configuration` 클래스는 `XxxConfig`, `@ConfigurationProperties` 클래스는 `XxxProperties`입니다. 위치는 [배치표](dto.md)를 따릅니다. | ktlint `standard:package-name`, `ArchitectureTest`(설정 접미사), 경로 일치는 리뷰 |
| 이름을 줄이지 않습니다(타입·함수·변수·파라미터·람다 인자·상수·파일). 한두 글자 이름(`r`·`o`·`e`·`rs`)과 줄임말(`req`·`res`·`ts`·`seq`·`qty`·`cnt`·`msg`·`repo`·`svc`·`cfg`) 대신 `request`·`resultSet`·`timestamp`·`quantity`처럼 역할을 드러냅니다. `id`와 줄임말이 아닌 두 글자 영어 낱말(`to`·`at`·`by`·`in`·`of`·`on`·`up`), `url`·`json`·`jwt`·`api`·`pg`처럼 굳은 말은 허용합니다. 람다의 `it`은 한 줄짜리 짧은 람다에서만 씁니다. | detekt(`VariableNaming`·`FunctionParameterNaming`·`ConstructorParameterNaming`·`LambdaParameterNaming`·`TopLevelPropertyNaming`·`ObjectPropertyNaming`의 이름 패턴, `override` 선언은 건너뜀), `CodeRuleTest`(catch 파라미터), 줄임말은 리뷰 |
| 의존성 이름은 타입 이름 전체를 camelCase로 씁니다(`getOrderService: GetOrderService`, `templateRepository: TemplateRepository`). 호출도 `getOrderService(query)`이고 `getOrder`·`templates`·`log`처럼 줄이지 않으며 테스트의 `@Autowired lateinit var`도 같습니다. | `ArchitectureTest`(Service·Repository·Handler·Gateway·Publisher·Adapter·Policy·Sender·Lock·Issuer·Hasher·Signer·Releaser·Reader·Store·Scanner·Searcher·Confirmer·Assembler·Control·Queue·Index·Gate 접미어 타입을 생성자로 받거나 `@Autowired`로 받은 필드). 지역 변수와 주입이 아닌 필드는 리뷰 |
| 함수 이름은 하는 일만 드러냅니다. 조건을 읊는 `tryXxx`(`tryAcquire`만 허용)·`xxxIfYyy`·`xxxWithoutYyy`·`forgetXxx`·`executeFreshXxx` 대신 `resumeAcceptIfNotRecorded` → `resumeAccept`처럼 씁니다. | detekt `FunctionNaming`(이름 패턴, 공백·한글이 든 시험 이름은 제외) |
| main 코드는 `runCatching` 대신 경계에서 `try`/`catch`로 잡고 로그를 남깁니다. 모양이 정해진 JSON은 `Map<String, Any>` 대신 타입 있는 클래스로 다룹니다. `@Modifying`에는 `flushAutomatically`·`clearAutomatically`를 붙이지 않고 필요한 `flush`·`clear`는 [영속성 규칙](architecture.md#트랜잭션과-영속성)대로 직접 부릅니다. | detekt `ForbiddenMethodCall`(main의 `kotlin.runCatching`), `CodeRuleTest`(main 소스의 `Map<String, Any`), `ArchitectureTest`(`@Modifying`에 `flushAutomatically`·`clearAutomatically` 지정) |
| 값과 컬렉션은 불변이 기본입니다. 정해진 값은 `enum`, 닫힌 결과 계층은 `sealed`, 의존성은 생성자 주입입니다(테스트 기반 클래스는 필드 주입 허용). main은 null 가능성을 타입과 분기로 처리합니다. | `ArchitectureTest`(main의 `@Autowired`·`@Value` 필드 주입, domain의 비정적 필드 final), 컴파일, 리뷰(setter 주입·가변 컬렉션·`var … by …`) |

`.editorconfig`의 `ktlint_standard_function-expression-body = disabled`는 포매터가 블록 본문을 표현식 본문으로 바꾸지 않게 하므로 유지합니다. Spotless는 `type`이 `kotlin`으로 시작하는 모듈의 `src/**/*.kt`에 적용되고 루트 `build.gradle.kts`·`settings.gradle.kts`는 포맷 검사 밖입니다. 서식 기준은 `.editorconfig`와 `./gradlew spotlessApply`의 결과입니다(IDE 포매터가 아님).

함수 길이·복잡도·중첩·인자 수와 위 표의 이름 패턴·`runCatching` 금지는 detekt(`config/detekt/detekt.yml`)가 `type`이 `kotlin`으로 시작하는 모듈의 main·test에 적용하며 `./gradlew detekt`로만 실행됩니다(`test`·`e2eTest`는 부르지 않음). 기존 위반은 `config/detekt/baseline/`에 있고, baseline은 새 위반 ID만 막습니다. baseline 선언이 더 나빠지는 것과 baseline 항목을 새로 넣는 변경은 리뷰가 봅니다. `SwallowedException`은 변수 이름만 바꿔도 통과해 꺼 두었습니다(`EmptyCatchBlock`은 유지).

## ID와 상수

| 규칙 | 검사 방법 |
|---|---|
| 저장소의 자동 증가 행 ID는 DB가 발급합니다. 외부에서 같은 작업을 식별하는 명령 ID·멱등키는 의도를 최초 기록할 때 만들거나 업무 식별자에서 파생하고, PG 재시도에는 저장한 키와 요청의 의미를 그대로 씁니다. 메시지 재전송은 [메시지 계약](dto.md#메시지-계약)을 따릅니다. | 재시도 통합 테스트, 리뷰 |
| 임대 토큰은 작업을 집을 때마다 새로 발급하고, 결과는 현재 토큰이 일치할 때만 기록합니다. | 임대 만료 후 이전 작업자의 결과를 무시하는 통합 테스트 |
| 업무 상수와 enum은 소유 타입 가까이에 두고 조정할 값은 `XxxProperties`에 둡니다. 토픽 이름은 생산·소비 경계의 설정이나 상수에서 관리하고 계약 테스트로 양쪽을 대조합니다. | 컴파일, 토픽 계약 테스트, 리뷰 |
| 패키지는 기능 → 계층 순으로 나눕니다(`com.commerce.<서비스>.<기능>.<domain·application·infra·presentation>`). 한 패키지에 바뀌는 이유가 다른 묶음이 보이면(예: 상품 관리와 SKU 관리, 관리자 API와 고객 API) 기능 하위 패키지로 나눕니다. 파일이 20개를 넘으면 한 번 살펴보는 신호로 삼되 숫자 상한은 두지 않습니다(근거: 마틴의 CCP·ADP는 개수가 아니라 같이 바뀌는지와 순환을 기준으로 삼고, 대형 오픈소스·기업 사례도 숫자 상한을 강제하지 않음). | 순환은 `ArchitectureTest`, 나머지는 리뷰 |
| 서비스의 메인 클래스는 서비스 루트 패키지(`com.commerce.<서비스>`)에 `<서비스>Application`으로 둡니다(예: `OrderApplication`). 시스템 시험이 여러 서비스의 메인 클래스를 한 파일에서 함께 쓰므로 모두 `Application`으로 두면 별칭 import가 필요해집니다. | 리뷰 |
