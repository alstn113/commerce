package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.dto.ListOrdersQuery
import com.daon.commerce.order.ordering.application.dto.OrderListItemResult
import com.daon.commerce.order.ordering.application.exception.OrderListTimeoutException
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.domain.OrderStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.dao.QueryTimeoutException
import java.time.Instant

class ListOrdersServiceTest :
    DescribeSpec({
        fun itemOf(orderId: Long): OrderListItemResult {
            return OrderListItemResult(
                orderId = orderId,
                status = "PAID",
                totalAmount = 1_000,
                discountAmount = 0,
                paidAmount = 1_000,
                canceledAmount = 0,
                canceledUnitCount = 0,
                itemCount = 1,
                representativeName = "상품",
                createdAt = Instant.parse("2026-11-28T01:02:03Z"),
            )
        }

        describe("내 주문 목록 읽기") {
            it("size보다 하나 더 읽어 달라고 한 번만 요청하고 조건을 그대로 넘긴다") {
                val orderRepository = mockk<OrderRepository>()
                every {
                    orderRepository.findPage(
                        userId = 7,
                        before = 100,
                        status = OrderStatus.PAID,
                        limit = 3,
                    )
                } returns listOf(itemOf(99), itemOf(98), itemOf(97))
                val listOrdersService = ListOrdersService(orderRepository)

                val page = listOrdersService(
                    ListOrdersQuery(
                        userId = 7,
                        before = 100,
                        size = 2,
                        status = OrderStatus.PAID,
                    ),
                )

                page.items.map { item -> item.orderId } shouldBe listOf(99L, 98L)
                page.nextCursor shouldBe 98L
                verify(exactly = 1) {
                    orderRepository.findPage(
                        userId = 7,
                        before = 100,
                        status = OrderStatus.PAID,
                        limit = 3,
                    )
                }
            }

            it("조회 기한을 넘기면 공개 코드를 가진 목록 시간 초과로 바꿔 던진다") {
                val orderRepository = mockk<OrderRepository>()
                val timeout = QueryTimeoutException("query timed out")
                every { orderRepository.findPage(any(), any(), any(), any()) } throws timeout
                val listOrdersService = ListOrdersService(orderRepository)

                val failure = shouldThrow<OrderListTimeoutException> {
                    listOrdersService(
                        ListOrdersQuery(
                            userId = 7,
                            before = null,
                            size = 20,
                            status = null,
                        ),
                    )
                }

                failure.cause shouldBe timeout
            }
        }
    })
