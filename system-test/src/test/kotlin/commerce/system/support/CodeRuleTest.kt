package commerce.system.support

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import java.io.File

class CodeRuleTest :
    DescribeSpec({
        val rootDirectory = findRootDirectory()
        val sourceFiles = findSourceFiles(rootDirectory)

        describe("코드 규칙") {
            it("읽을 소스가 있다") {
                sourceFiles.size shouldBeGreaterThan 100
            }

            it("주석이 없다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .filter { indexedLine -> containsComment(indexedLine.value) }
                        .map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
                }
                violations.shouldBeEmpty()
            }

            it("함수는 표현식 본문 대신 블록 본문과 return으로 쓴다") {
                val violations = sourceFiles.flatMap { sourceFile ->
                    sourceFile.lines
                        .withIndex()
                        .filter { indexedLine -> isExpressionBodyFunction(indexedLine.value) }
                        .map { indexedLine -> "${sourceFile.path}:${indexedLine.index + 1}" }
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
    })

private val SOURCE_SETS = listOf("src/main/kotlin", "src/test/kotlin")

private val ALLOWED_SHORT_NAMES = setOf("id", "it", "to", "at", "of", "on", "by", "in", "up")

private val DEPENDENCY_TYPE_SUFFIXES =
    listOf("Service", "Repository", "Handler", "Port", "Gateway", "Publisher", "Adapter", "Policy", "Sender", "Lock")

private val FORBIDDEN_TYPE_SUFFIXES =
    listOf("Dto", "Info", "Vo", "View", "Summary", "Row", "Props", "Configuration", "Req", "Res", "Util", "Utils")

private val TOP_LEVEL_TYPE_PATTERN =
    Regex(
        "^(?:(?:public|private|internal|data|sealed|abstract|open|enum|annotation|value|inline|fun)\\s+)*" +
            "(?:class|interface|object|typealias)\\s+([A-Za-z_][A-Za-z0-9_]*)",
    )

private val EXPRESSION_BODY_PATTERN =
    Regex(
        "^\\s*(?:(?:override|private|internal|protected|public|operator|suspend|inline|infix|open|abstract)\\s+)*" +
            "fun\\s+[^{=]*\\)\\s*(?::\\s*[^{=]+)?=",
    )

private val SHORT_NAME_PATTERNS =
    listOf(
        Regex("\\b(?:val|var)\\s+([a-z][a-zA-Z0-9]?)\\b\\s*[:=]"),
        Regex("[({,]\\s*([a-z][a-zA-Z0-9]?)\\s*:\\s*[A-Z]"),
        Regex("\\{\\s*([a-z][a-zA-Z0-9]?)\\s*(?:,\\s*[a-z_][a-zA-Z0-9_]*\\s*)*->"),
        Regex("\\{\\s*[a-z_][a-zA-Z0-9_]*\\s*,\\s*([a-z][a-zA-Z0-9]?)\\s*->"),
    )

private val DEPENDENCY_PATTERN =
    Regex(
        "(?:(?:private|protected)\\s+val|lateinit\\s+var)\\s+([a-z][A-Za-z0-9]*)\\s*:\\s*([A-Z][A-Za-z0-9]*)\\s*[,)]?\\s*$",
    )

private fun findRootDirectory(): File {
    return generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
        .first { directory -> File(directory, "settings.gradle.kts").exists() }
}

private fun findSourceFiles(rootDirectory: File): List<SourceFile> {
    val settingsText = File(rootDirectory, "settings.gradle.kts").readText()
    val modulePaths = Regex("includeWithFlags\\(\":([a-z:-]+)\"")
        .findAll(settingsText)
        .map { match -> match.groupValues[1].replace(':', '/') }
        .toList()
    return modulePaths.flatMap { modulePath ->
        SOURCE_SETS.flatMap { sourceSet ->
            File(rootDirectory, "$modulePath/$sourceSet")
                .walkTopDown()
                .filter { file -> file.extension == "kt" }
                .map { file ->
                    SourceFile(
                        path = file.relativeTo(rootDirectory).path,
                        lines = file.readLines(),
                    )
                }
                .toList()
        }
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

private fun isExpressionBodyFunction(line: String): Boolean {
    return EXPRESSION_BODY_PATTERN.containsMatchIn(removeStringLiterals(line))
}

private fun findShortNames(line: String): List<String> {
    val code = removeStringLiterals(line)
    return SHORT_NAME_PATTERNS
        .flatMap { pattern -> pattern.findAll(code).map { match -> match.groupValues[1] }.toList() }
        .filter { name -> name !in ALLOWED_SHORT_NAMES }
}

private fun findShortenedDependencyNames(line: String): List<String> {
    val match = DEPENDENCY_PATTERN.find(removeStringLiterals(line)) ?: return emptyList()
    val name = match.groupValues[1]
    val typeName = match.groupValues[2]
    if (DEPENDENCY_TYPE_SUFFIXES.none { suffix -> typeName.endsWith(suffix) }) {
        return emptyList()
    }
    val expectedName = typeName.replaceFirstChar { character -> character.lowercaseChar() }
    if (name == expectedName) {
        return emptyList()
    }
    return listOf("$name: $typeName")
}

private fun findTopLevelTypeNames(sourceFile: SourceFile): List<String> {
    return sourceFile.lines
        .mapNotNull { line -> TOP_LEVEL_TYPE_PATTERN.find(line)?.groupValues?.get(1) }
}

private fun hasForbiddenSuffix(typeName: String): Boolean {
    return FORBIDDEN_TYPE_SUFFIXES.any { suffix -> typeName.endsWith(suffix) && typeName != suffix }
}
