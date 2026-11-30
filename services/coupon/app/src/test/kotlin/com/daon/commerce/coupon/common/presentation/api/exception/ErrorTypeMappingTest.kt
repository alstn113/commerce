package com.daon.commerce.coupon.common.presentation.api.exception

import com.daon.commerce.coupon.common.application.exception.BaseException
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AssignableTypeFilter
import java.io.File

class ErrorTypeMappingTest :
    DescribeSpec({
        val rootDirectory =
            generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
                .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AssignableTypeFilter(BaseException::class.java))
        val subclasses = scanner
            .findCandidateComponents("com.daon.commerce.coupon")
            .map { beanDefinition -> checkNotNull(beanDefinition.beanClassName).substringAfterLast('.') }
            .toSet()
        val mappingSource =
            File(
                rootDirectory,
                "services/coupon/app/src/main/kotlin/com/daon/commerce/coupon/common/" +
                    "presentation/api/exception/ErrorTypeMapping.kt",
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
            it("중간 추상 타입을 거친 것까지 구체 BaseException 하위 예외를 전부 명시한다") {
                (subclasses - mapped).shouldBeEmpty()
            }
            it("없어진 예외의 분기가 남아 있지 않다") {
                (mapped - subclasses).shouldBeEmpty()
            }
        }
    })
