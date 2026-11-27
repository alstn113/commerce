package commerce.coupon.common.presentation.api.exception

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import java.io.File

class ErrorTypeMappingTest :
    DescribeSpec({
        val rootDirectory =
            generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
                .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val exceptionSources =
            File(rootDirectory, "coupon/core/src/main/kotlin/commerce/coupon")
                .walkTopDown()
                .filter { file -> file.extension == "kt" && file.parentFile.path.endsWith("application/exception") }
                .map { file -> file.readText() }
                .toList()
        val subclassPattern = Regex("class (\\w+)\\s*(?:\\([^)]*\\))?\\s*:\\s*BaseException\\(")
        val subclasses =
            exceptionSources
                .mapNotNull { source -> subclassPattern.find(source)?.groupValues?.get(1) }
                .toSet()
        val mappingSource =
            File(
                rootDirectory,
                "coupon/app/src/main/kotlin/commerce/coupon/common/presentation/api/exception/ErrorTypeMapping.kt",
            ).readText()
        val mapped =
            Regex("^\\s*is (\\w+Exception) ->", RegexOption.MULTILINE)
                .findAll(mappingSource)
                .map { match -> match.groupValues[1] }
                .toSet()

        describe("errorTypeOf") {
            it("예외와 분기를 실제로 읽었다") {
                subclasses.shouldNotBeEmpty()
                mapped.shouldNotBeEmpty()
            }
            it("BaseException의 하위 예외를 전부 명시한다") {
                (subclasses - mapped).shouldBeEmpty()
            }
            it("없어진 예외의 분기가 남아 있지 않다") {
                (mapped - subclasses).shouldBeEmpty()
            }
        }
    })
