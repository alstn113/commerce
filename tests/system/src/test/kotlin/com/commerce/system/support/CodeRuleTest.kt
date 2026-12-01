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

            it("tests/support 빌드 스크립트는 서비스 프로젝트에 의존하지 않는다(코드 의존은 ArchitectureTest)") {
                val supportBuildScripts = buildScripts.filter { buildScript ->
                    buildScript.path.startsWith("tests/support/")
                }
                supportBuildScripts.shouldNotBeEmpty()
                val violations = supportBuildScripts.flatMap { buildScript ->
                    buildScript.lines
                        .withIndex()
                        .filter { indexedLine -> indexedLine.value.contains("project(\":services") }
                        .map { indexedLine -> "${buildScript.path}:${indexedLine.index + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("main 코드에 타입 없는 맵을 쓰지 않는다(tests/support는 시험 코드, runCatching은 detekt가 봄)") {
                val violations = sourceFiles
                    .filter { sourceFile ->
                        sourceFile.path.contains("/src/main/") && !sourceFile.path.startsWith("tests/support/")
                    }.flatMap { sourceFile ->
                        sourceFile.lines
                            .withIndex()
                            .filter { indexedLine ->
                                val code = removeStringLiterals(indexedLine.value)
                                code.contains(UNTYPED_MAP)
                            }.map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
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

            it("요청 본문 검증은 Valid 다음에 RequestBody 순서로 쓴다") {
                val violations = sourceFiles
                    .filter { sourceFile -> sourceFile.path.contains("/src/main/") }
                    .flatMap { sourceFile ->
                        findRequestBodyBeforeValidLines(sourceFile.lines)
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

            it("Controller의 요청 처리 메서드는 모두 ResponseEntity를 돌려준다") {
                val violations = sourceFiles
                    .filter { sourceFile -> isController(sourceFile.path) }
                    .flatMap { sourceFile ->
                        findNonResponseEntityHandlerLines(sourceFile.lines)
                            .map { lineIndex -> "${sourceFile.path}:${lineIndex + 1}" }
                    }
                violations.shouldBeEmpty()
            }

            it("catch 파라미터 이름을 한두 글자로 줄이지 않는다(그 밖의 이름은 detekt가 봄)") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .filter { indexedLine ->
                            SHORT_CATCH_PARAMETER_PATTERN.containsMatchIn(removeStringLiterals(indexedLine.value))
                        }.map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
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

            it("catch 파라미터가 한두 글자면 위반이고 풀어 쓴 이름은 통과시킨다") {
                SHORT_CATCH_PARAMETER_PATTERN.containsMatchIn("} catch (e: IOException) {") shouldBe true
                SHORT_CATCH_PARAMETER_PATTERN.containsMatchIn("} catch (ex: Exception) {") shouldBe true
                SHORT_CATCH_PARAMETER_PATTERN.containsMatchIn("} catch (exception: Exception) {") shouldBe false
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

            it("RequestBody가 Valid보다 앞에 온 파라미터는 같은 줄이든 줄바꿈 뒤든 위반이다") {
                val lines = listOf(
                    "fun a(@RequestBody @Valid request: AddRequest) {",
                    "fun b(",
                    "    @RequestBody",
                    "    @Valid request: ChangeRequest,",
                    ")",
                )
                findRequestBodyBeforeValidLines(lines) shouldBe listOf(0, 2)
            }

            it("Valid 다음에 RequestBody를 쓴 파라미터와 Valid만 쓴 Params는 통과시킨다") {
                val lines = listOf(
                    "fun a(@Valid @RequestBody request: AddRequest) {",
                    "fun b(@Valid params: ListParams) {",
                )
                findRequestBodyBeforeValidLines(lines).shouldBeEmpty()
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

            it("요청 처리 메서드가 ResponseEntity가 아닌 타입이나 Unit을 돌려주면 위반이다") {
                val lines = listOf(
                    "    @GetMapping(\"/api/v1/cart\")",
                    "    fun cart(@CurrentUserId userId: Long): List<CartLineResponse> {",
                    "    @PostMapping(\"/api/v1/cart/items/{skuId}\")",
                    "    fun add(@CurrentUserId userId: Long, @Valid @RequestBody request: AddCartItemRequest) {",
                    "    @DeleteMapping(\"/api/v1/exhibitions/{exhibitionId}\")",
                    "    @ResponseStatus(HttpStatus.NO_CONTENT)",
                    "    fun delete(",
                    "        @PathVariable exhibitionId: Long,",
                    "    ) {",
                    "    @PostMapping(\"/api/v1/webhooks/toss\")",
                    "    fun webhook(@RequestBody request: WebhookRequest): ResponseEntity<Unit> {",
                )
                findNonResponseEntityHandlerLines(lines) shouldBe listOf(1, 3, 6, 10)
            }

            it("ResponseEntity를 돌려주는 요청 처리 메서드와 매핑 없는 보조 함수는 통과시킨다") {
                val lines = listOf(
                    "    @PostMapping(\"/api/v1/users\")",
                    "    fun register(@Valid @RequestBody request: Request): ResponseEntity<RegisteredUserResponse> {",
                    "    @DeleteMapping(\"/api/v1/products/{productId}\")",
                    "    @ApiResponse(responseCode = \"204\", description = \"No Content\")",
                    "    fun delete(",
                    "        @PathVariable productId: Long,",
                    "    ): ResponseEntity<Void> {",
                    "    private fun respond(result: UsageCommandResult): UsageReply {",
                )
                findNonResponseEntityHandlerLines(lines).shouldBeEmpty()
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

private const val UNTYPED_MAP = "Map<String, Any"

private val SHORT_CATCH_PARAMETER_PATTERN = Regex("""\bcatch\s*\(\s*[a-z][a-zA-Z0-9]?\s*:""")

private val FUNCTION_START_PATTERN =
    Regex(
        "^\\s*(?:(?:override|private|internal|protected|public|operator|suspend|inline|infix|open|abstract)\\s+)*" +
            "fun\\s+(?!interface\\b)",
    )

private const val RAW_STRING_QUOTE = "\"\"\""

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
        }.filter { file -> file.name.endsWith(".gradle.kts") }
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
        }.filter { file -> file.extension == "sql" && file.invariantSeparatorsPath.contains("/src/main/resources/db/") }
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

private val REQUEST_BODY_BEFORE_VALID_PATTERN = Regex("""@RequestBody\s+@Valid""")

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
        }.map { indexedLine -> indexedLine.index }
}

private val REQUEST_MAPPING_PATTERN = Regex("""^\s*@(Get|Post|Put|Patch|Delete|Request)Mapping\b""")

private val RESPONSE_ENTITY_RETURN_PATTERN = Regex("""\)\s*:\s*ResponseEntity<(?!Unit>)""")

private fun findNonResponseEntityHandlerLines(lines: List<String>): List<Int> {
    val codeLines = lines.map { line -> removeStringLiterals(line) }
    val functionIndexes = codeLines.indices
        .filter { lineIndex -> REQUEST_MAPPING_PATTERN.containsMatchIn(codeLines[lineIndex]) }
        .map { mappingIndex -> findFunctionStartIndex(codeLines, mappingIndex) }
    return functionIndexes.filterNot { functionIndex ->
        val signature = readSignature(codeLines, functionIndex)
        RESPONSE_ENTITY_RETURN_PATTERN.containsMatchIn(signature)
    }
}

private fun findFunctionStartIndex(codeLines: List<String>, mappingIndex: Int): Int {
    return (mappingIndex until codeLines.size).first { lineIndex ->
        FUNCTION_START_PATTERN.containsMatchIn(codeLines[lineIndex])
    }
}

private fun readSignature(codeLines: List<String>, functionIndex: Int): String {
    val signatureEnd = (functionIndex until codeLines.size).first { lineIndex ->
        codeLines[lineIndex].trimEnd().endsWith("{")
    }
    return codeLines
        .subList(functionIndex, signatureEnd + 1)
        .joinToString(" ")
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

private fun findRequestBodyBeforeValidLines(lines: List<String>): List<Int> {
    val text = lines.joinToString("\n")
    return REQUEST_BODY_BEFORE_VALID_PATTERN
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
        }.map { indexedLine -> indexedLine.index }
}
