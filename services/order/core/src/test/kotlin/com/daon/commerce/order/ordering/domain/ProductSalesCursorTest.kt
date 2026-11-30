package com.daon.commerce.order.ordering.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.util.Base64

class ProductSalesCursorTest :
    DescribeSpec({
        describe("판매 집계 커서") {
            it("승인 시각과 시도 ID를 인코딩했다가 그대로 읽는다") {
                val cursor = ProductSalesCursor(
                    approvedAt = Instant.parse("2026-11-26T03:00:00.123456Z"),
                    attemptId = "6f1c2b9e-0d84-4a52-9c37-2a7a8d6f0b11",
                )

                ProductSalesCursor.parse(cursor.encode()) shouldBe cursor
            }

            it("URL에 그대로 실을 수 있는 문자만 쓴다") {
                val cursor = ProductSalesCursor(
                    approvedAt = Instant.parse("2026-11-26T03:00:00Z"),
                    attemptId = "attempt_?~&=",
                )

                cursor.encode().matches(Regex("[A-Za-z0-9_-]+")) shouldBe true
            }

            it("Base64가 아니거나 구분자·시각·시도 ID가 틀리면 null이다") {
                fun encode(text: String): String {
                    return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
                }

                ProductSalesCursor.parse("not a cursor!") shouldBe null
                ProductSalesCursor.parse(encode("2026-11-26T03:00:00Z")) shouldBe null
                ProductSalesCursor.parse(encode("yesterday|a")) shouldBe null
                ProductSalesCursor.parse(encode("2026-11-26T03:00:00Z|")) shouldBe null
                ProductSalesCursor.parse(encode("2026-11-26T03:00:00Z|${"a".repeat(65)}")) shouldBe null
            }
        }
    })
