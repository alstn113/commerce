package commerce.coupon.common.presentation.api.exception

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import java.io.File

class ErrorTypeMappingTest : DescribeSpec({
    val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    val exceptionSources = File(root, "coupon/core/src/main/kotlin/commerce/coupon").walkTopDown()
        .filter { it.extension == "kt" && it.parentFile.path.endsWith("application/exception") }
        .map { it.readText() }.toList()
    val subclasses = exceptionSources.mapNotNull { Regex("class (\\w+)\\s*(?:\\([^)]*\\))?\\s*:\\s*BaseException\\(").find(it)?.groupValues?.get(1) }.toSet()
    val mappingSource = File(root, "coupon/app/src/main/kotlin/commerce/coupon/common/presentation/api/exception/ErrorTypeMapping.kt").readText()
    val mapped = Regex("^\\s*is (\\w+Exception) ->", RegexOption.MULTILINE).findAll(mappingSource).map { it.groupValues[1] }.toSet()

    describe("errorTypeOf") {
        it("예외와 분기를 실제로 읽었다") {
            subclasses.shouldNotBeEmpty()
            mapped.shouldNotBeEmpty()
        }
        it("BaseException의 하위 예외를 전부 명시한다") { (subclasses - mapped).shouldBeEmpty() }
        it("없어진 예외의 분기가 남아 있지 않다") { (mapped - subclasses).shouldBeEmpty() }
    }
})
