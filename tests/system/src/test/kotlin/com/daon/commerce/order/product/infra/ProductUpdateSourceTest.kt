package com.daon.commerce.order.product.infra

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import java.io.File

class ProductUpdateSourceTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val sources = File(rootDirectory, "services/order")
            .walkTopDown()
            .filter { file -> file.extension == "kt" && file.path.contains("/src/main/") }
            .toList()
        val searchableColumnWrite = Regex(
            "\\.set\\(\\s*product\\.(name|category|representativeAmount|status|version)\\b|" +
                "set\\s+product\\.(name|category|representativeAmount|status|version)\\b|" +
                "UPDATE\\s+products\\s+SET[^;]*\\b(name|category|representative_amount|status|version)\\s*=",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )

        val skuWrite = Regex(
            "\\.set\\(\\s*sku\\.(priceAmount|status|productStatus)\\b|" +
                "UPDATE\\s+skus\\s+SET[^;]*\\b(price_amount|status|product_status)\\s*=",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )

        describe("SKU 갱신 SQL") {
            it("SKU 가격·상태·상품 상태 복제를 바꾸는 갱신은 SkuQueryRepository 한 곳이고 그 갱신은 ProductChangeHandler만 부른다") {
                val writers = sources
                    .filter { file -> skuWrite.containsMatchIn(file.readText()) }
                    .map { file -> file.name }
                val callers = sources
                    .filter { file -> file.readText().contains("skuRepository.update(") }
                    .map { file -> file.name }

                writers shouldContainExactly listOf("SkuQueryRepository.kt")
                callers shouldContainExactly listOf("ProductChangeHandler.kt")
            }
        }

        describe("상품 갱신 SQL") {
            it("검색 대상 필드와 version을 바꾸는 갱신은 ProductQueryRepository 한 곳에만 있다") {
                sources.shouldNotBeEmpty()
                val writers = sources
                    .filter { file -> searchableColumnWrite.containsMatchIn(file.readText()) }
                    .map { file -> file.name }

                writers shouldContainExactly listOf("ProductQueryRepository.kt")
            }
        }
    })
