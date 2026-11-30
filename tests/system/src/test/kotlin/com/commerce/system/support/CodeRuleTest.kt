package com.commerce.system.support

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.io.File

class CodeRuleTest :
    DescribeSpec({
        val rootDirectory = findRootDirectory()
        val sourceFiles = findSourceFiles(rootDirectory)
        val buildScripts = findBuildScripts(rootDirectory)
        val migrationScripts = findMigrationScripts(rootDirectory)

        describe("코드 규칙") {
            it("읽을 소스가 있다") {
                sourceFiles.size shouldBeGreaterThan 100
            }

            it("빌드 스크립트를 읽었다") {
                buildScripts.size shouldBeGreaterThan 0
            }

            it("마이그레이션 SQL을 읽었다") {
                migrationScripts.size shouldBeGreaterThan 3
            }

            it("마이그레이션 SQL의 주석은 줄 전체를 쓰는 왜 한 줄뿐이고 파일마다 두 개까지다") {
                val violations = migrationScripts.flatMap { migrationScript ->
                    findCommentViolations(
                        path = migrationScript.path,
                        lines = migrationScript.lines,
                        containsCommentToken = ::containsSqlComment,
                        allowedPrefix = ALLOWED_SQL_COMMENT_PREFIX,
                    )
                }
                violations.shouldBeEmpty()
            }

            it("마이그레이션의 인덱스와 제약 이름은 종류와 테이블 이름으로 시작한다") {
                val violations = migrationScripts.flatMap { migrationScript ->
                    findConstraintNameViolations(migrationScript)
                }
                violations.shouldBeEmpty()
            }

            it("주석은 줄 전체를 쓰는 왜 한 줄뿐이고 파일마다 두 개까지다") {
                val violations = (sourceFiles + buildScripts).flatMap { sourceFile ->
                    findCommentViolations(sourceFile.path, sourceFile.lines)
                }
                violations.shouldBeEmpty()
            }

            it("빌드 스크립트는 의존성 좌표 문자열 대신 버전 카탈로그를 쓴다") {
                val coordinate = Regex("\"[a-z0-9.]+:[a-z0-9-]+(:[^\"]*)?\"")
                val violations = buildScripts.flatMap { buildScript ->
                    buildScript.lines
                        .withIndex()
                        .filter { indexedLine -> coordinate.containsMatchIn(indexedLine.value) }
                        .map { indexedLine -> "${buildScript.path}:${indexedLine.index + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("tests/support는 서비스 프로젝트와 서비스 패키지에 의존하지 않는다") {
                val supportFiles = (sourceFiles + buildScripts).filter { sourceFile ->
                    sourceFile.path.startsWith("tests/support/")
                }
                supportFiles.shouldNotBeEmpty()
                val servicePackages = gradleServiceProjectPaths()
                    .filter { path -> ':' !in path }
                    .map { service -> "com.commerce.$service." }
                val violations = supportFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .filter { indexedLine ->
                            indexedLine.value.contains("project(\":services") ||
                                servicePackages.any { servicePackage -> indexedLine.value.contains(servicePackage) }
                        }
                        .map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("모듈 시험은 고정 시간 대기 대신 조건을 기다린다(tests/system은 ArchitectureTest가 봄)") {
                val moduleTestFiles = sourceFiles.filter { sourceFile ->
                    sourceFile.path.contains("/src/test/") && !sourceFile.path.startsWith("tests/system/")
                }
                moduleTestFiles.shouldNotBeEmpty()
                val violations = moduleTestFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .filter { indexedLine ->
                            FIXED_SLEEP_PATTERN.containsMatchIn(removeStringLiterals(indexedLine.value))
                        }
                        .map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("함수 이름에 조건을 읊지 않는다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .filter { indexedLine -> CONDITION_FUNCTION_NAME_PATTERN.containsMatchIn(indexedLine.value) }
                        .map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("main 코드에 runCatching·타입 없는 맵·영속성 컨텍스트 플래그를 쓰지 않는다(tests/support는 시험 코드)") {
                val violations = sourceFiles
                    .filter { sourceFile ->
                        sourceFile.path.contains("/src/main/") && !sourceFile.path.startsWith("tests/support/")
                    }
                    .flatMap { sourceFile ->
                        sourceFile.lines
                            .withIndex()
                            .filter { indexedLine ->
                                val code = removeStringLiterals(indexedLine.value)
                                FORBIDDEN_MAIN_CODE.any { forbidden -> code.contains(forbidden) }
                            }
                            .map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
                    }
                violations.shouldBeEmpty()
            }

            it("함수는 표현식 본문 대신 블록 본문과 return으로 쓴다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    findExpressionBodyLines(sourceFile.lines).map { lineIndex -> "${sourceFile.path}:${lineIndex + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("같은 패키지의 클래스는 import하지 않는다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    findSamePackageImportLines(sourceFile.lines)
                        .map { lineIndex -> "${sourceFile.path}:${lineIndex + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("요청 본문 검증은 RequestBody 다음에 Valid 순서로 쓴다") {
                val violations = sourceFiles
                    .filter { sourceFile -> sourceFile.path.contains("/src/main/") }
                    .flatMap { sourceFile ->
                        findValidBeforeRequestBodyLines(sourceFile.lines)
                            .map { lineIndex -> "${sourceFile.path}:${lineIndex + 1}" }
                    }
                violations.shouldBeEmpty()
            }

            it("Controller는 Command·Query를 변수로 만들고 Service 결과도 변수에 담은 뒤 응답을 만든다") {
                val violations = sourceFiles
                    .filter { sourceFile -> isController(sourceFile.path) }
                    .flatMap { sourceFile ->
                        findChainedServiceCallLines(sourceFile.lines)
                            .map { lineIndex -> "${sourceFile.path}:${lineIndex + 1}" }
                    }
                violations.shouldBeEmpty()
            }

            it("Controller는 응답 객체를 변수로 만들고 ResponseEntity 호출을 줄마다 나눠 쓴다") {
                val violations = sourceFiles
                    .filter { sourceFile -> isController(sourceFile.path) }
                    .flatMap { sourceFile ->
                        findResponseEntityChainLines(sourceFile.lines)
                            .map { lineIndex -> "${sourceFile.path}:${lineIndex + 1}" }
                    }
                violations.shouldBeEmpty()
            }

            it("한두 글자 이름을 쓰지 않는다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .flatMap { indexedLine ->
                            findShortNames(indexedLine.value).map { name ->
                                "${sourceFile.path}:${indexedLine.index + 1} $name"
                            }
                        }
                }
                violations.shouldBeEmpty()
            }

            it("의존성 선언을 읽었다") {
                sourceFiles.sumOf { sourceFile -> sourceFile.lines.sumOf { line -> findDependencies(line).size } }
                    .shouldBeGreaterThan(300)
            }

            it("주입받는 의존성의 이름은 타입 이름 그대로다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .flatMap { indexedLine ->
                            findShortenedDependencyNames(indexedLine.value).map { name ->
                                "${sourceFile.path}:${indexedLine.index + 1} $name"
                            }
                        }
                }
                violations.shouldBeEmpty()
            }

            it("금지한 접미어로 타입 이름을 짓지 않는다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    findTopLevelTypeNames(sourceFile)
                        .filter { typeName -> hasForbiddenSuffix(typeName) }
                        .map { typeName -> "${sourceFile.path} $typeName" }
                }
                violations.shouldBeEmpty()
            }

            it("파일 하나에 최상위 타입은 하나이고 파일 이름과 같다") {
                val violations = sourceFiles.mapNotNull { sourceFile ->
                    val typeNames = findTopLevelTypeNames(sourceFile)
                    val fileName = File(sourceFile.path).nameWithoutExtension
                    if (typeNames.size > 1) {
                        return@mapNotNull "${sourceFile.path} ${typeNames.joinToString()}"
                    }
                    if (typeNames.size == 1 && typeNames.single() != fileName) {
                        return@mapNotNull "${sourceFile.path} ${typeNames.single()}"
                    }
                    return@mapNotNull null
                }
                violations.shouldBeEmpty()
            }
        }

        describe("검사 자체") {
            it("선언과 = 가 다른 줄에 있는 표현식 본문도 찾는다") {
                val lines = listOf(
                    "fun total(",
                    "    price: Long,",
                    "    quantity: Long = 1,",
                    "): Long = price * quantity",
                )
                findExpressionBodyLines(lines) shouldBe listOf(0)
            }

            it("기본값이 있는 파라미터와 블록 본문, 본문 없는 선언은 통과시킨다") {
                val lines = listOf(
                    "fun total(quantity: Long = 1): Long {",
                    "    return quantity",
                    "}",
                    "fun touch(",
                    "    id: String,",
                    "): Boolean",
                )
                findExpressionBodyLines(lines).shouldBeEmpty()
            }

            it("여러 줄 선언에서 줄 맨 앞에 온 한두 글자 파라미터 이름도 찾는다") {
                findShortNames("    pg: PgPayment?,") shouldBe listOf("pg")
                findShortNames("    private val q: String,") shouldBe listOf("q")
                findShortNames("    id: Long,").shouldBeEmpty()
            }

            it("한 줄 생성자에 몰린 의존성의 이름도 검사한다") {
                val line = "class Placement(private val orderRepo: OrderRepository, private val clock: Clock) {"
                findShortenedDependencyNames(line) shouldBe listOf("orderRepo: OrderRepository")
            }

            it("한 줄 생성자의 마지막 의존성과 여러 줄 생성자의 의존성도 검사한다") {
                val oneLine = "class Placement(private val clock: Clock, private val orderRepo: OrderRepository) {"
                findShortenedDependencyNames(oneLine) shouldBe listOf("orderRepo: OrderRepository")
                findShortenedDependencyNames("    private val orderRepo: OrderRepository,") shouldBe
                    listOf("orderRepo: OrderRepository")
                findShortenedDependencyNames("    private val orderRepo: OrderRepository") shouldBe
                    listOf("orderRepo: OrderRepository")
            }

            it("접근자 없는 생성자 프로퍼티와 nullable·기본값이 붙은 의존성의 이름도 검사한다") {
                findShortenedDependencyNames("    val orders: OrderRepository,") shouldBe
                    listOf("orders: OrderRepository")
                findShortenedDependencyNames("    private val orders: OrderRepository? = null,") shouldBe
                    listOf("orders: OrderRepository")
                findShortenedDependencyNames("    val orderRepository: OrderRepository?,").shouldBeEmpty()
            }

            it("타입 이름 그대로 쓴 의존성과 접미어가 없는 타입은 통과시킨다") {
                val line = "class Placement(private val orderRepository: OrderRepository, private val clock: Clock) {"
                findShortenedDependencyNames(line).shouldBeEmpty()
            }

            it("같은 패키지 클래스를 import한 줄만 위반이고 다른 패키지와 별칭 import는 통과시킨다") {
                val lines = listOf(
                    "package com.commerce.catalog.search.application",
                    "",
                    "import com.commerce.catalog.search.application.CursorSigner",
                    "import com.commerce.catalog.search.application.dto.SearchProductsQuery",
                    "import com.commerce.catalog.search.application.Searcher as Finder",
                )
                findSamePackageImportLines(lines) shouldBe listOf(2)
            }

            it("Valid가 RequestBody보다 앞에 온 파라미터는 같은 줄이든 줄바꿈 뒤든 위반이다") {
                val lines = listOf(
                    "fun a(@Valid @RequestBody request: AddRequest) {",
                    "fun b(",
                    "    @Valid",
                    "    @RequestBody request: ChangeRequest,",
                    ")",
                )
                findValidBeforeRequestBodyLines(lines) shouldBe listOf(0, 2)
            }

            it("RequestBody 다음에 Valid를 쓴 파라미터와 Valid만 쓴 Params는 통과시킨다") {
                val lines = listOf(
                    "fun a(@RequestBody @Valid request: AddRequest) {",
                    "fun b(@Valid params: ListParams) {",
                )
                findValidBeforeRequestBodyLines(lines).shouldBeEmpty()
            }

            it("Service 인자로 값을 바로 만들거나 호출 결과를 바로 감싸면 위반이다") {
                val lines = listOf(
                    "        return AccessTokenResponse.from(issueAccessTokenService(request.toCommand()))",
                    "        deleteExhibitionService(DeleteExhibitionCommand(exhibitionId, expectedVersion))",
                    "        return respond(confirmPaymentService(command))",
                    "        return getCartService(query).map { line -> CartLineResponse.from(line) }",
                    "        addCartItemService(",
                )
                findChainedServiceCallLines(lines) shouldBe listOf(0, 1, 2, 3, 4)
            }

            it("Command와 Query를 변수로 넘기고 결과를 변수에 담는 Service 호출은 통과시킨다") {
                val lines = listOf(
                    "        val result = issueAccessTokenService(command)",
                    "        enterFirstComeService(command)",
                    "        val entry = getFirstComeEntryService(query) ?: return StatusResponse(\"NONE\")",
                    "        val result = retryOnDuplicateKey { reserveCouponService(command) }",
                    "    private val registerUserService: RegisterUserService,",
                )
                findChainedServiceCallLines(lines).shouldBeEmpty()
            }

            it("ResponseEntity를 한 줄에 이어 쓰거나 body에 변수가 아닌 식을 넘기면 위반이다") {
                val lines = listOf(
                    "        return ResponseEntity.status(HttpStatus.CREATED).body(RegisteredUserResponse(userId))",
                    "        return ResponseEntity.ok().build()",
                    "            .body(PopularProductsResponse.from(result))",
                )
                findResponseEntityChainLines(lines) shouldBe listOf(0, 1, 2)
            }

            it("ResponseEntity를 줄마다 나누고 body에 변수를 넘기면 통과시킨다") {
                val lines = listOf(
                    "    fun get(): ResponseEntity<UserResponse> {",
                    "        return ResponseEntity",
                    "            .status(HttpStatus.CREATED)",
                    "            .body(response)",
                    "import org.springframework.http.ResponseEntity",
                )
                findResponseEntityChainLines(lines).shouldBeEmpty()
            }

            it("여러 줄 문자열 안의 // 는 주석으로 보지 않는다") {
                val lines = blankRawStrings(
                    listOf(
                        "val query = \"\"\"",
                        "    // SELECT 1",
                        "    \"\"\"",
                    ),
                )
                lines.filter { line -> containsComment(line) }.shouldBeEmpty()
            }

            it("여러 줄 문자열이 끝난 뒤의 주석은 찾는다") {
                val lines = blankRawStrings(listOf("val query = \"\"\"SELECT 1\"\"\" // 이유"))
                lines.filter { line -> containsComment(line) }.size shouldBe 1
            }

            it("줄 전체를 쓰는 왜 주석은 허용한다") {
                val lines = listOf("    // 왜: 상품 ID 순으로 잠가 교착을 피합니다")
                findCommentViolations("Sample.kt", lines).shouldBeEmpty()
            }

            it("왜 주석이 아닌 주석과 KDoc과 줄 끝 주석과 본문 없는 왜 주석은 위반이다") {
                val lines = listOf(
                    "// 주문을 만든다",
                    "/** 설명 */",
                    "val quantity = 1 // 왜: 줄 끝",
                    "// 왜: ",
                )
                findCommentViolations("Sample.kt", lines).size shouldBe 4
            }

            it("왜 주석은 파일마다 두 개를 넘으면 위반이다") {
                val lines = List(3) { "// 왜: 이유" }
                findCommentViolations("Sample.kt", lines).size shouldBe 1
            }

            it("고정 시간 대기 호출을 찾고 조건을 기다리는 호출은 넘긴다") {
                FIXED_SLEEP_PATTERN.containsMatchIn("Thread.sleep(100)") shouldBe true
                FIXED_SLEEP_PATTERN.containsMatchIn("TimeUnit.SECONDS.sleep(1)") shouldBe true
                FIXED_SLEEP_PATTERN.containsMatchIn("eventually { ready() }") shouldBe false
            }

            it("SQL은 줄 전체를 쓰는 왜 주석만 허용하고 줄 끝 주석과 블록 주석은 위반이다") {
                val lines = listOf(
                    "-- 왜: 이유",
                    "-- 설명",
                    "status VARCHAR(10) NOT NULL, -- PENDING / SENT",
                    "/* 블록 */",
                    "INSERT INTO notes VALUES ('--')",
                )
                val violations = findCommentViolations(
                    path = "V1__sample.sql",
                    lines = lines,
                    containsCommentToken = ::containsSqlComment,
                    allowedPrefix = ALLOWED_SQL_COMMENT_PREFIX,
                )
                violations.size shouldBe 3
            }
        }
    })

private const val ALLOWED_COMMENT_PREFIX = "// 왜: "

private const val ALLOWED_SQL_COMMENT_PREFIX = "-- 왜: "

private const val MAX_ALLOWED_COMMENTS_PER_FILE = 2

private val SOURCE_SETS = listOf("src/main/kotlin", "src/test/kotlin")

private val ALLOWED_SHORT_NAMES = setOf("id", "it", "to", "at", "of", "on", "by", "in", "up")

private val DEPENDENCY_TYPE_SUFFIXES =
    listOf(
        "Service",
        "Repository",
        "Handler",
        "Gateway",
        "Publisher",
        "Adapter",
        "Policy",
        "Sender",
        "Lock",
        "Issuer",
        "Hasher",
        "Signer",
        "Releaser",
        "Reader",
        "Store",
        "Scanner",
        "Searcher",
        "Confirmer",
        "Assembler",
        "Control",
        "Queue",
        "Index",
        "Gate",
    )

private val CONDITION_FUNCTION_NAME_PATTERN =
    Regex(
        "\\bfun\\s+(?:[A-Za-z]+\\.)?" +
            "(?:try(?!Acquire\\b)[A-Z]\\w*|\\w+If[A-Z]\\w*|\\w+Without[A-Z]\\w*|forget\\w*|executeFresh\\w*)" +
            "\\s*\\(",
    )

private val FIXED_SLEEP_PATTERN = Regex("""\bThread\.sleep\(|\bTimeUnit\.[A-Z_]+\.sleep\(""")

private val FORBIDDEN_MAIN_CODE =
    listOf("runCatching", "Map<String, Any", "flushAutomatically", "clearAutomatically")

private val FORBIDDEN_TYPE_SUFFIXES =
    listOf(
        "Dto",
        "Info",
        "Vo",
        "View",
        "Summary",
        "Row",
        "Props",
        "Configuration",
        "Req",
        "Res",
        "Util",
        "Utils",
        "ReplyBody",
    )

private val TOP_LEVEL_TYPE_PATTERN =
    Regex(
        "^(?:(?:public|private|internal|data|sealed|abstract|open|enum|annotation|value|inline|fun)\\s+)*" +
            "(?:class|interface|object|typealias)\\s+([A-Za-z_][A-Za-z0-9_]*)",
    )

private val FUNCTION_START_PATTERN =
    Regex(
        "^\\s*(?:(?:override|private|internal|protected|public|operator|suspend|inline|infix|open|abstract)\\s+)*" +
            "fun\\s+(?!interface\\b)",
    )

private const val RAW_STRING_QUOTE = "\"\"\""

private val SHORT_NAME_PATTERNS =
    listOf(
        Regex("\\b(?:val|var)\\s+([a-z][a-zA-Z0-9]?)\\b\\s*[:=]"),
        Regex("[({,]\\s*([a-z][a-zA-Z0-9]?)\\s*:\\s*[A-Z]"),
        Regex("\\{\\s*([a-z][a-zA-Z0-9]?)\\s*(?:,\\s*[a-z_][a-zA-Z0-9_]*\\s*)*->"),
        Regex("\\{\\s*[a-z_][a-zA-Z0-9_]*\\s*,\\s*([a-z][a-zA-Z0-9]?)\\s*->"),
        Regex(
            "^\\s*(?:@[\\w.:]+(?:\\([^)]*\\))?\\s+|" +
                "(?:private|protected|internal|public|override|open|vararg|val|var|noinline|crossinline)\\s+)*" +
                "([a-z][a-zA-Z0-9]?)\\s*:\\s*[A-Z]",
        ),
    )

private val DEPENDENCY_PATTERN =
    Regex(
        "(?:\\bval|lateinit\\s+var)\\s+([a-z][A-Za-z0-9]*)\\s*:\\s*([A-Z][A-Za-z0-9]*)\\??" +
            "(?=\\s*(?:[,)=]|$))",
    )

private fun findRootDirectory(): File {
    return generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
        .first { directory -> File(directory, "settings.gradle.kts").exists() }
}

private fun findSourceFiles(rootDirectory: File): List<SourceFile> {
    return gradleModuleDirectories().flatMap { modulePath ->
        SOURCE_SETS.flatMap { sourceSet ->
            File(rootDirectory, "$modulePath/$sourceSet")
                .walkTopDown()
                .filter { file -> file.extension == "kt" }
                .map { file -> readSourceFile(rootDirectory, file) }
                .toList()
        }
    }
}

private fun findBuildScripts(rootDirectory: File): List<SourceFile> {
    return rootDirectory
        .walkTopDown()
        .onEnter { directory ->
            directory == rootDirectory ||
                directory.name !in setOf("build", ".gradle", ".git", "node_modules")
        }
        .filter { file -> file.name.endsWith(".gradle.kts") }
        .map { file -> readSourceFile(rootDirectory, file) }
        .toList()
}

private val CREATE_TABLE_PATTERN = Regex("""^\s*CREATE TABLE (\w+)""")
private val CONSTRAINT_NAME_PATTERNS = listOf(
    Regex("""^\s*UNIQUE KEY (\w+)""") to "uk",
    Regex("""^\s*FULLTEXT KEY (\w+)""") to "ft",
    Regex("""^\s*KEY (\w+)""") to "idx",
    Regex("""^\s*CONSTRAINT (\w+)""") to "chk",
)

private fun findConstraintNameViolations(migrationScript: SourceFile): List<String> {
    var tableName = ""
    val violations = mutableListOf<String>()
    migrationScript.lines.forEachIndexed { lineIndex, line ->
        CREATE_TABLE_PATTERN.find(line)?.let { match -> tableName = match.groupValues[1] }
        CONSTRAINT_NAME_PATTERNS.forEach { (pattern, prefix) ->
            val name = pattern.find(line)?.groupValues?.get(1)
            if (name != null && !name.startsWith("${prefix}_${tableName}_")) {
                violations += "${migrationScript.path}:${lineIndex + 1} $name"
            }
        }
    }
    return violations
}

private fun findMigrationScripts(rootDirectory: File): List<SourceFile> {
    return rootDirectory
        .walkTopDown()
        .onEnter { directory ->
            directory == rootDirectory ||
                directory.name !in setOf("build", ".gradle", ".git", "node_modules")
        }
        .filter { file -> file.extension == "sql" && file.invariantSeparatorsPath.contains("/src/main/resources/db/") }
        .map { file -> SourceFile(path = file.relativeTo(rootDirectory).path, lines = file.readLines()) }
        .toList()
}

private fun readSourceFile(rootDirectory: File, file: File): SourceFile {
    return SourceFile(
        path = file.relativeTo(rootDirectory).path,
        lines = blankRawStrings(file.readLines()),
    )
}

private fun blankRawStrings(lines: List<String>): List<String> {
    var insideRawString = false
    return lines.map { line ->
        val code = StringBuilder()
        var rest = line
        while (true) {
            val quoteIndex = rest.indexOf(RAW_STRING_QUOTE)
            if (quoteIndex < 0) {
                if (!insideRawString) {
                    code.append(rest)
                }
                break
            }
            if (!insideRawString) {
                code.append(rest, 0, quoteIndex)
            }
            code.append("\"\"")
            insideRawString = !insideRawString
            rest = rest.substring(quoteIndex + RAW_STRING_QUOTE.length)
        }
        code.toString()
    }
}

private fun removeStringLiterals(line: String): String {
    return line.replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"")
}

private fun containsComment(line: String): Boolean {
    val code = removeStringLiterals(line)
    val trimmed = code.trimStart()
    if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.matches(Regex("^\\*(\\s.*|/.*)?$"))) {
        return true
    }
    return code.contains(Regex("(?<!:)//")) || code.contains("/*")
}

private fun containsSqlComment(line: String): Boolean {
    val code = line.replace(Regex("'(?:''|[^'])*'"), "''")
    return code.contains("--") || code.contains("/*") || code.trimStart().startsWith("#")
}

private fun isAllowedComment(line: String, allowedPrefix: String): Boolean {
    val trimmed = line.trimStart()
    return trimmed.startsWith(allowedPrefix) && trimmed.removePrefix(allowedPrefix).isNotBlank()
}

private fun findCommentViolations(
    path: String,
    lines: List<String>,
    containsCommentToken: (String) -> Boolean = ::containsComment,
    allowedPrefix: String = ALLOWED_COMMENT_PREFIX,
): List<String> {
    val commentLines = lines.withIndex().filter { indexedLine -> containsCommentToken(indexedLine.value) }
    val forbiddenComments = commentLines
        .filterNot { indexedLine -> isAllowedComment(indexedLine.value, allowedPrefix) }
        .map { indexedLine -> "$path:${indexedLine.index + 1}" }
    val allowedCount = commentLines.size - forbiddenComments.size
    if (allowedCount > MAX_ALLOWED_COMMENTS_PER_FILE) {
        return forbiddenComments + "$path: 왜 주석 ${allowedCount}개(최대 ${MAX_ALLOWED_COMMENTS_PER_FILE}개)"
    }
    return forbiddenComments
}

private fun findExpressionBodyLines(lines: List<String>): List<Int> {
    val codeLines = lines.map { line -> removeStringLiterals(line) }
    return codeLines.indices.filter { lineIndex ->
        FUNCTION_START_PATTERN.containsMatchIn(codeLines[lineIndex]) &&
            hasExpressionBody(
                codeLines = codeLines,
                startLineIndex = lineIndex,
            )
    }
}

private fun hasExpressionBody(codeLines: List<String>, startLineIndex: Int): Boolean {
    var depth = 0
    var opened = false
    for (lineIndex in startLineIndex until codeLines.size) {
        val line = codeLines[lineIndex]
        for (charIndex in line.indices) {
            val character = line[charIndex]
            if (!opened && (character == '{' || character == '=')) {
                return false
            }
            if (character == '(') {
                depth += 1
                opened = true
            } else if (character == ')') {
                depth -= 1
                if (opened && depth == 0) {
                    val afterParameters = line.substring(charIndex + 1).substringBefore('{')
                    return afterParameters.contains('=')
                }
            }
        }
    }
    return false
}

private val VALID_BEFORE_REQUEST_BODY_PATTERN = Regex("""@Valid\s+@RequestBody""")

private val SERVICE_CALL_PATTERN = Regex("""\b[a-z]\w*Service\(""")

private val SPLIT_SERVICE_CALL_PATTERN =
    Regex("""^\s*(val\s+\w+\s*=\s*)?(retryOnDuplicateKey\s*\{\s*)?[a-z]\w*Service\(\w+\)(\s*\})?(\s*\?:\s*\S.*)?$""")

private val RESPONSE_ENTITY_SAME_LINE_CALL_PATTERN = Regex("""\bResponseEntity\.\w+\(""")

private val RESPONSE_ENTITY_BODY_PATTERN = Regex("""^\s*\.body\(""")

private val RESPONSE_ENTITY_BODY_VARIABLE_PATTERN = Regex("""^\s*\.body\(\w+\)$""")

private fun findResponseEntityChainLines(lines: List<String>): List<Int> {
    return lines
        .withIndex()
        .filter { indexedLine ->
            RESPONSE_ENTITY_SAME_LINE_CALL_PATTERN.containsMatchIn(indexedLine.value) ||
                (
                    RESPONSE_ENTITY_BODY_PATTERN.containsMatchIn(indexedLine.value) &&
                        !RESPONSE_ENTITY_BODY_VARIABLE_PATTERN.matches(indexedLine.value)
                    )
        }
        .map { indexedLine -> indexedLine.index }
}

private fun isController(path: String): Boolean {
    return path.contains("/src/main/") && path.contains("/presentation/api/") && path.endsWith("Controller.kt")
}

private val PACKAGE_PATTERN = Regex("""^package ([\w.]+)""")

private val IMPORT_PATTERN = Regex("""^import ([\w.]+)\.\w+$""")

private fun findSamePackageImportLines(lines: List<String>): List<Int> {
    val packageName = lines.firstNotNullOfOrNull { line -> PACKAGE_PATTERN.find(line)?.groupValues?.get(1) }
        ?: return emptyList()
    return lines
        .withIndex()
        .filter { indexedLine -> IMPORT_PATTERN.find(indexedLine.value)?.groupValues?.get(1) == packageName }
        .map { indexedLine -> indexedLine.index }
}

private fun findValidBeforeRequestBodyLines(lines: List<String>): List<Int> {
    val text = lines.joinToString("\n")
    return VALID_BEFORE_REQUEST_BODY_PATTERN
        .findAll(text)
        .map { match -> text.substring(0, match.range.first).count { character -> character == '\n' } }
        .toList()
}

private fun findChainedServiceCallLines(lines: List<String>): List<Int> {
    return lines
        .withIndex()
        .filter { indexedLine ->
            SERVICE_CALL_PATTERN.containsMatchIn(indexedLine.value) &&
                !SPLIT_SERVICE_CALL_PATTERN.matches(indexedLine.value)
        }
        .map { indexedLine -> indexedLine.index }
}

private fun findShortNames(line: String): List<String> {
    val code = removeStringLiterals(line)
    return SHORT_NAME_PATTERNS
        .flatMap { pattern -> pattern.findAll(code).map { match -> match.groupValues[1] }.toList() }
        .filter { name -> name !in ALLOWED_SHORT_NAMES }
        .distinct()
}

private fun findDependencies(line: String): List<Pair<String, String>> {
    return DEPENDENCY_PATTERN
        .findAll(removeStringLiterals(line))
        .map { match -> match.groupValues[1] to match.groupValues[2] }
        .filter { dependency -> DEPENDENCY_TYPE_SUFFIXES.any { suffix -> dependency.second.endsWith(suffix) } }
        .toList()
}

private fun findShortenedDependencyNames(line: String): List<String> {
    return findDependencies(line)
        .filter { dependency -> dependency.first != toExpectedDependencyName(dependency.second) }
        .map { dependency -> "${dependency.first}: ${dependency.second}" }
}

private fun toExpectedDependencyName(typeName: String): String {
    return typeName.replaceFirstChar { character -> character.lowercaseChar() }
}

private fun findTopLevelTypeNames(sourceFile: SourceFile): List<String> {
    return sourceFile.lines
        .mapNotNull { line -> TOP_LEVEL_TYPE_PATTERN.find(line)?.groupValues?.get(1) }
}

private fun hasForbiddenSuffix(typeName: String): Boolean {
    return FORBIDDEN_TYPE_SUFFIXES.any { suffix -> typeName.endsWith(suffix) && typeName != suffix }
}
