Kotlin 코드는 파일당 최상위 타입 하나와 블록 본문을 기준으로 읽기 쉽게 작성합니다.

# 코드 작성 규칙

| 규칙 | 검사 방법 |
|---|---|
| 파일당 최상위 타입은 최대 하나이고 파일 이름을 타입과 맞춥니다. 함수 전용 파일, sealed 부모에 중첩한 하위 타입, 파일 내부용 `private` 함수는 허용합니다. `private` 보조 타입과 `typealias`도 최상위 타입으로 셉니다. 테스트 파일에도 적용합니다. | ktlint `standard:filename`, 타입 수와 이름은 `ArchitectureTest`(바이트코드라 `typealias`는 못 보므로 리뷰) |
| 직접 작성하는 main·test·빌드 코드에는 주석을 쓰지 않습니다. 이름·타입·테스트로 드러낼 수 없는 이유(잠금 순서, 외부 시스템의 직관에 어긋나는 계약, 재시도·멱등의 근거)만 줄 전체를 쓰는 `// 왜: 이유` 한 줄(Flyway SQL은 `-- 왜: 이유`)로 쓸 수 있고 파일마다 두 개까지입니다. KDoc·블록·줄 끝 주석, 주석 처리한 코드, TODO는 금지입니다. 쓰기 전에 이름·타입을 바꾸거나 규칙·테스트·문서로 옮길 수 있는지 봅니다. | `CodeRuleTest`가 `.kt`·`*.gradle.kts`·`src/main/resources/db/**/*.sql`에서 허용 형식 밖의 주석과 파일당 두 개 초과를 찾습니다(문자열 안은 건너뜀). 이유가 정말 못 드러나는지는 리뷰 |
| 본문이 있는 함수와 계산 getter는 블록으로 쓰고 반환값은 `return`으로 명시합니다. `Unit` 함수, 본문 없는 선언, 람다의 마지막 값, 프로퍼티 초기화는 각 문법을 따릅니다. | `CodeRuleTest`(`fun` 선언에서 `{`보다 `=`가 먼저 오면 위반, 여러 줄 선언 포함). getter는 리뷰 |
| 같은 패키지에 있는 클래스는 import하지 않습니다. 인터페이스를 `application/`으로 옮기면 같은 패키지가 되어 import가 남기 쉽습니다. | `CodeRuleTest`(파일의 `package`와 같은 패키지를 가리키는 `import`가 있으면 위반, 별칭 import는 제외) |
| 요청 본문 파라미터는 `@Valid @RequestBody request: XxxRequest` 순서로 씁니다(`@Valid`가 앞). 쿼리·경로를 묶은 `Params`는 `@Valid params: XxxParams`입니다. | `CodeRuleTest`(`@RequestBody`가 `@Valid` 앞에 오면 위반) |
| Controller 본문은 세 단계로 나눕니다. `val command = request.toCommand()`(읽기는 `val query`), `val result = xxxService(command)`, `val response = XxxResponse.from(result)`(응답을 돌려주는 모양은 아래 규칙). Command·Query를 Service 호출 안에서 만들거나(`xxxService(request.toCommand())`) 결과를 바로 감싸지(`XxxResponse.from(xxxService(...))`) 않고, Service 인자는 변수 하나입니다. 반환값이 없는 Service는 `val command` 다음 줄에서 부릅니다. | `CodeRuleTest`(Controller 파일의 Service 호출 줄이 변수 하나만 받고 결과를 `val`에 담는 모양이 아니면 위반) |
| 응답 객체는 `val response = RegisteredUserResponse(userId)`처럼 먼저 변수로 만들고, `ResponseEntity`는 `return ResponseEntity` 다음 줄부터 호출마다 줄을 나눠 `.status(HttpStatus.CREATED)`·`.body(response)` 순으로 씁니다(`.body`에는 변수만 넘김). | `CodeRuleTest`(Controller의 `ResponseEntity` 체인). 호출마다 줄을 나누는 것은 아래 「줄바꿈과 서식」의 점 체인 규칙(Controller는 연산자 2개 이상)이 ktlint로도 막습니다 |
| 요청 처리 메서드(`@GetMapping`·`@PostMapping`·`@PutMapping`·`@PatchMapping`·`@DeleteMapping`·`@RequestMapping`)는 모두 `ResponseEntity<T>`를 돌려줍니다. 200 읽기는 `.ok()`, 생성은 `.status(HttpStatus.CREATED)`, 본문 없는 응답은 `ResponseEntity<Void>`에 `.ok().build()`(200)·`.noContent().build()`(204)입니다. 상태는 `ResponseEntity`로만 정하고 `@ResponseStatus`는 쓰지 않습니다. 같은 상태를 `docs/contracts/openapi/<서비스>.yaml`에도 적습니다. | `CodeRuleTest`(Controller 파일의 매핑 메서드 시그니처가 `ResponseEntity<`로 끝나지 않으면 위반). 상태가 계약과 맞는지는 리뷰 |
| 패키지 세그먼트는 소문자이고 소스 경로와 일치합니다. `@Configuration` 클래스는 `XxxConfig`, `@ConfigurationProperties` 클래스는 `XxxProperties`입니다. 등록은 서비스마다 Application 클래스의 `@ConfigurationPropertiesScan` 하나로 하고, 특정 프로필에서만 쓰는 필수 값(user 로컬 관리자)은 스캔에 잡히지 않게 `@ConfigurationProperties`를 달지 않고 그 프로필의 빈이 `Binder`로 묶습니다. 위치는 [배치표](dto.md)를 따릅니다. | ktlint `standard:package-name`, `ArchitectureTest`(설정 접미사), 경로 일치는 리뷰 |
| 한 업무 개념에는 계층이 달라도 같은 용어를 씁니다. 새 타입은 다루는 대상과 실제 역할을 함께 드러냅니다. 예를 들어 상품 관리자 목록은 `ListAdminProductsService`, DB 폴백에 넘기는 검색 조건은 `FallbackSearchQuery`입니다. `Manager`·`Processor`·`Coordinator`처럼 여러 역할을 뜻할 수 있는 이름은 쓰기 전에 구체적인 업무 동사나 경계 명칭으로 표현할 수 있는지 확인합니다. 팀이 합의한 업무 용어와 외부 계약의 기존 이름은 존중합니다. | 리뷰 |
| 이름을 줄이지 않습니다(타입·함수·변수·파라미터·람다 인자·상수·파일). 한두 글자 이름(`r`·`o`·`e`·`rs`)과 줄임말(`req`·`res`·`ts`·`seq`·`qty`·`cnt`·`msg`·`repo`·`svc`·`cfg`) 대신 `request`·`resultSet`·`timestamp`·`quantity`처럼 역할을 드러냅니다. `id`와 줄임말이 아닌 두 글자 영어 낱말(`to`·`at`·`by`·`in`·`of`·`on`·`up`), `url`·`json`·`jwt`·`api`·`pg`처럼 굳은 말은 허용합니다. 람다의 `it`은 한 줄짜리 짧은 람다에서만 씁니다. | detekt(`VariableNaming`·`FunctionParameterNaming`·`ConstructorParameterNaming`·`LambdaParameterNaming`·`TopLevelPropertyNaming`·`ObjectPropertyNaming`의 이름 패턴, `override` 선언은 건너뜀), `CodeRuleTest`(catch 파라미터), 줄임말은 리뷰 |
| 의존성 이름은 타입 이름 전체를 camelCase로 씁니다(`getOrderService: GetOrderService`, `templateRepository: TemplateRepository`). 호출도 `getOrderService(query)`이고 `getOrder`·`templates`·`log`처럼 줄이지 않으며 테스트의 `@Autowired lateinit var`도 같습니다. | `ArchitectureTest`(Service·Repository·Handler·Gateway·Publisher·Adapter·Policy·Sender·Lock·Issuer·Hasher·Signer·Releaser·Reader·Store·Scanner·Searcher·Confirmer·Assembler·Control·Queue·Index·Gate 접미어 타입을 생성자로 받거나 `@Autowired`로 받은 필드). 지역 변수와 주입이 아닌 필드는 리뷰 |
| 함수 이름은 하는 일만 드러냅니다. 조건을 읊는 `tryXxx`(`tryAcquire`만 허용)·`xxxIfYyy`·`xxxWithoutYyy`·`forgetXxx`·`executeFreshXxx` 대신 `resumeAcceptIfNotRecorded` → `resumeAccept`처럼 씁니다. | detekt `FunctionNaming`(이름 패턴, 공백·한글이 든 시험 이름은 제외) |
| 팩토리 이름은 `from(source)`가 이 타입이 아닌 객체 하나(또는 그 목록)를 이 타입으로 바꿀 때(응답·메시지·엔티티·결과 매핑)이고 `of(a, b, …)`는 원시값·여러 값을 모아 만들거나 값 객체를 만들 때(`Email.of(rawEmail)`)입니다. 값을 계산하는 정책·판정 함수는 팩토리가 아니므로 대상이 아닙니다. | 리뷰 |
| main 코드는 `runCatching` 대신 경계에서 `try`/`catch`로 잡고 로그를 남깁니다. 모양이 정해진 JSON은 `Map<String, Any>` 대신 타입 있는 클래스로 다룹니다. `@Modifying`에는 `flushAutomatically`·`clearAutomatically`를 붙이지 않고 필요한 `flush`·`clear`는 [영속성 규칙](architecture.md#트랜잭션과-영속성)대로 직접 부릅니다. | detekt `ForbiddenMethodCall`(main의 `kotlin.runCatching`), `CodeRuleTest`(main 소스의 `Map<String, Any`), `ArchitectureTest`(`@Modifying`에 `flushAutomatically`·`clearAutomatically` 지정) |
| 네트워크 경계에서 JSON은 직렬화 도구로 읽고 쓰며, URL의 경로 변수와 쿼리는 URI 템플릿·빌더에 맡깁니다. 경계를 넘는 필수 업무 값은 DTO·명시적인 인자로 전달합니다. 검색 질의 정규화처럼 문법이 따로 있는 입력은 그 규칙에 맞게 처리합니다. | 리뷰, HTTP·메시지 계약 테스트 |
| 값과 컬렉션은 불변이 기본입니다. 정해진 값은 `enum`, 닫힌 결과 계층은 `sealed`, 의존성은 생성자 주입입니다(테스트 기반 클래스는 필드 주입 허용). main은 null 가능성을 타입과 분기로 처리합니다. | `ArchitectureTest`(main의 `@Autowired`·`@Value` 필드 주입, domain의 비정적 필드 final), 컴파일, 리뷰(setter 주입·가변 컬렉션·`var … by …`) |

`.editorconfig`의 `ktlint_standard_function-expression-body = disabled`는 포매터가 블록 본문을 표현식 본문으로 바꾸지 않게 하므로 유지합니다. Spotless는 `type`이 `kotlin`으로 시작하는 모듈의 `src/**/*.kt`에 적용되고 루트 `build.gradle.kts`·`settings.gradle.kts`는 포맷 검사 밖입니다. 서식 기준은 `.editorconfig`와 `./gradlew spotlessApply`의 결과입니다(IDE 포매터가 아님). 줄을 나누는 기준은 아래 「줄바꿈과 서식」 표가 정본입니다.

함수 길이·복잡도·중첩·인자 수와 위 표의 이름 패턴·`runCatching` 금지는 detekt(`config/detekt/detekt.yml`)가 `type`이 `kotlin`으로 시작하는 모듈의 main·test에 적용하며 `./gradlew detekt`로만 실행됩니다(`test`·`e2eTest`는 부르지 않음). 기존 위반은 `config/detekt/baseline/`에 있고, baseline은 새 위반 ID만 막습니다. baseline 선언이 더 나빠지는 것과 baseline 항목을 새로 넣는 변경은 리뷰가 봅니다. `SwallowedException`은 변수 이름만 바꿔도 통과해 꺼 두었습니다(`EmptyCatchBlock`은 유지).

## 줄바꿈과 서식

줄을 나눌지는 감이 아니라 아래 표로 정합니다. 서식은 `.editorconfig`(ktlint 코드 스타일 `intellij_idea` + 표의 규칙을 하나씩 켠 것)가 정하고 `./gradlew spotlessApply`가 고치며 `spotlessCheck`가 막습니다. 「ktlint」인 규칙은 어기면 `spotlessCheck`가 실패하고 고칠 수 있는 것은 `spotlessApply`가 고칩니다. 「리뷰」는 도구가 없어 작성할 때 직접 지킵니다.

| 대상 | 줄을 나누는 때 | 예 | 검사 |
|---|---|---|---|
| 줄 길이 | 120자를 넘기 전에 직접 나눕니다(자동으로 나눠 주지 않음) | | ktlint `max-line-length` |
| 선언(생성자·함수·`data class`·`enum`) | 파라미터가 4개 이상이거나 한 줄에 안 들어갈 때만 한 줄에 하나씩 쓰고 끝에 쉼표를 둡니다. 3개 이하이고 들어가면 한 줄입니다 | `fun find(id: Long, now: Instant): Order {` | ktlint `class-signature`·`function-signature`(`…_greater_or_equal_than = 4`) |
| 호출 인자 | 한 줄에 안 들어가면 모든 인자를 한 줄에 하나씩 쓰고(일부만 이어 붙이지 않음) 끝에 쉼표를 둡니다. 이름 붙은 인자가 4개 이상이면 한 줄에 들어가도 나눕니다 |  | ktlint `argument-list-wrapping`·`trailing-comma-on-call-site`. 4개 이상 나누기는 리뷰 |
| 명명 인자 | 인자가 셋 이상이거나 같은 타입 인자가 둘 이상인 Kotlin 호출은 이름을 붙입니다(Java API는 위치 인자) | `ReserveRequest(orderId = 1, userId = 2)` | 리뷰 |
| 점 체인(`.`·`?.`) | 연산자가 4개 이상이면 호출마다 줄을 나누고 점을 줄 앞에 둡니다. Controller는 2개 이상입니다. Controller 밖의 2~3개는 한 줄도 되고 읽기 어려우면 나눕니다 | `ResponseEntity`·`.status(HttpStatus.CREATED)`·`.body(response)`를 한 줄씩 | ktlint `chain-method-continuation`(Controller는 `.editorconfig`의 `[**/presentation/api/*Controller.kt]`). Controller 밖 2~3개는 리뷰 |
| `ResponseEntity` | `return ResponseEntity` 다음 줄부터 호출마다 나누고 `.body`에는 변수만 넘깁니다 | 위 응답 규칙 | `CodeRuleTest`(위 체인 규칙이 줄 나누기를 함께 막음) |
| 조건식·이항 연산 | 한 줄에 안 들어가면 피연산자마다 한 줄에 쓰고 연산자는 앞 줄 끝에 둡니다. `&&`와 `\|\|`를 섞으면 괄호로 묶습니다 |  | ktlint `condition-wrapping`·`binary-expression-wrapping`·`expression-operand-wrapping`·`mixed-condition-operators` |
| 제어문·문장 | 한 줄에 문장 하나(세미콜론 금지)이고 `if`·`else`는 한 가지라도 여러 줄이면 모두 중괄호, 여러 줄 `for`·`while`도 중괄호입니다. 제어문과 여러 문장 람다는 블록으로 펼칩니다 | | ktlint `no-semi`·`statement-wrapping`·`if-else-bracing`·`if-else-wrapping`·`multiline-if-else`·`multiline-loop`·`function-literal`. 한 문장짜리 제어문을 블록으로 펼치는 것은 리뷰 |
| `when` | 분기 하나라도 여러 줄이면 모든 분기 사이에 빈 줄을 둡니다 | | ktlint `blank-line-between-when-conditions` |
| 빈 줄 | 선언(클래스·함수·프로퍼티 묶음) 앞에 빈 줄 하나를 둡니다. 연속 빈 줄, 여는 중괄호 바로 뒤, 닫는 중괄호 바로 앞, 인자·파라미터 목록 안, 클래스 본문 첫 줄의 빈 줄은 없앱니다 | | ktlint `blank-line-before-declaration`·`no-consecutive-blank-lines`·`no-empty-first-line-in-method-block`·`no-blank-line-before-rbrace`·`no-blank-line-in-list`·`no-empty-first-line-in-class-body` |
| 여러 줄 문자열 | `"""`의 안쪽은 코드 들여쓰기에 맞춰 `trimIndent()`로 씁니다. 긴 SQL·JPQL은 절마다 줄을 나눕니다 | | ktlint `string-template-indent`. 절 나누기는 리뷰 |
| import | 와일드카드와 쓰지 않는 import를 두지 않고 순서는 도구가 정합니다. 같은 패키지 import는 금지입니다 | | ktlint `no-wildcard-imports`·`no-unused-imports`·`import-ordering`, 같은 패키지는 `CodeRuleTest` |
| 함수 본문 | 블록과 `return`으로 씁니다(표현식 본문 금지) | | `.editorconfig`의 `function-expression-body = disabled`(포매터가 바꾸지 않게), `CodeRuleTest` |

**왜 이 기준인가.**

- `ktlint_official`(ktlint 자체 스타일)로 바꾸고 `.editorconfig`만 맞춰 시험하면 860개 파일에서 +12,202·−7,340줄이 바뀌었고 `multiline-expression-wrapping`(대입 오른쪽을 다음 줄로)만 켜도 356개 파일이 바뀌며 자동으로 못 고치는 위반이 남았습니다. 표현식 본문 금지·`val x = foo(`로 시작하는 기존 규칙과도 충돌해서 `intellij_idea`를 유지하고 필요한 규칙을 하나씩 켰습니다.
- 점 체인의 임계값은 3이면 179개 파일, 2이면 468개 파일이 바뀌는 반면 4(ktlint 기본)는 74개 파일이라 4로 두고, 사용자가 정한 `ResponseEntity` 줄 나누기가 걸리는 Controller 파일에만 2를 줍니다.
- detekt에는 줄 길이·서식 규칙(`MaxLineLength`·`detekt-formatting`)을 켜지 않아 ktlint와 같은 사실을 두 번 검사하거나 서로 다른 기준을 내지 않습니다. 서식의 기준은 ktlint 하나입니다.
- `.editorconfig`를 바꾼 뒤에는 `./gradlew --stop`으로 데몬을 끈 다음 `spotlessApply`를 돌립니다. Spotless가 ktlint 설정을 데몬 안에 캐시해 새 설정이 늦게 반영될 수 있습니다.

## ID와 상수

| 규칙 | 검사 방법 |
|---|---|
| 저장소의 자동 증가 행 ID는 DB가 발급합니다. 외부에서 같은 작업을 식별하는 명령 ID·멱등키는 의도를 최초 기록할 때 만들거나 업무 식별자에서 파생하고, PG 재시도에는 저장한 키와 요청의 의미를 그대로 씁니다. 메시지 재전송은 [메시지 계약](dto.md#메시지-계약)을 따릅니다. | 재시도 통합 테스트, 리뷰 |
| 임대 토큰은 작업을 집을 때마다 새로 발급하고, 결과는 현재 토큰이 일치할 때만 기록합니다. | 임대 만료 후 이전 작업자의 결과를 무시하는 통합 테스트 |
| 업무 상수와 enum은 소유 타입 가까이에 두고 조정할 값은 `XxxProperties`에 둡니다. 토픽 이름은 생산·소비 경계의 설정이나 상수에서 관리하고 계약 테스트로 양쪽을 대조합니다. | 컴파일, 토픽 계약 테스트, 리뷰 |
| 패키지는 기능 → 계층 순으로 나눕니다(`com.commerce.<서비스>.<기능>.<domain·application·infra·presentation>`). 한 패키지에 바뀌는 이유가 다른 묶음이 보이면(예: 상품 관리와 SKU 관리, 관리자 API와 고객 API) 기능 하위 패키지로 나눕니다. 파일이 20개를 넘으면 한 번 살펴보는 신호로 삼되 숫자 상한은 두지 않습니다(근거: 마틴의 CCP·ADP는 개수가 아니라 같이 바뀌는지와 순환을 기준으로 삼고, 대형 오픈소스·기업 사례도 숫자 상한을 강제하지 않음). | 순환은 `ArchitectureTest`, 나머지는 리뷰 |
| 서비스의 메인 클래스는 서비스 루트 패키지(`com.commerce.<서비스>`)에 `<서비스>Application`으로 둡니다(예: `OrderApplication`). 시스템 시험이 여러 서비스의 메인 클래스를 한 파일에서 함께 쓰므로 모두 `Application`으로 두면 별칭 import가 필요해집니다. | 리뷰 |
