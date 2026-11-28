package com.daon.commerce.order.ordering.application.dto

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class ListOrdersQueryTest :
    DescribeSpec({
        fun queryOf(before: Long? = null, size: Int = 20): ListOrdersQuery {
            return ListOrdersQuery(
                userId = 1,
                before = before,
                size = size,
                status = null,
            )
        }

        describe("내 주문 목록 조회 조건") {
            it("size는 1과 50을 허용한다") {
                queryOf(size = 1).size shouldBe 1
                queryOf(size = 50).size shouldBe 50
            }

            it("size가 0 이하이거나 50을 넘으면 만들 수 없다") {
                shouldThrow<IllegalArgumentException> { queryOf(size = 0) }
                shouldThrow<IllegalArgumentException> { queryOf(size = 51) }
            }

            it("before는 없거나 1 이상이어야 한다") {
                queryOf(before = null).before shouldBe null
                queryOf(before = 1).before shouldBe 1L
                shouldThrow<IllegalArgumentException> { queryOf(before = 0) }
            }
        }
    })
