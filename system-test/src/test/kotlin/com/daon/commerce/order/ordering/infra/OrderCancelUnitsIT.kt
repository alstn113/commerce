package com.daon.commerce.order.ordering.infra

import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.domain.OrderUnit
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.InvalidDataAccessApiUsageException
import org.springframework.transaction.support.TransactionTemplate

class OrderCancelUnitsIT : AbstractIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    @Autowired lateinit var transactionTemplate: TransactionTemplate

    private fun cancelInTransaction(orderId: Long, units: List<OrderUnit>) {
        transactionTemplate.execute {
            orderRepository.cancelUnits(
                orderId = orderId,
                units = units,
                now = TestClock.instant(),
            )
        }
    }

    private fun canceledUnitIds(orderId: Long): List<Long> {
        return orderDatabase
            .sql("SELECT id FROM order_units WHERE order_id = ? AND canceled_at IS NOT NULL ORDER BY id")
            .param(orderId)
            .query { resultSet, _ -> resultSet.getLong(1) }
            .list()
    }

    @Test
    fun `이미 취소한 수량을 다시 넘기면 예외로 같은 트랜잭션이 롤백돼 수량도 카운터도 그대로다`() {
        val orderId = orderOf(1, product(1_000) to 3)
        val units = orderRepository.activeUnits(orderId)
        cancelInTransaction(orderId = orderId, units = listOf(units[0]))
        listedOrder(orderId).canceledUnitCount shouldBe 1

        shouldThrow<InvalidDataAccessApiUsageException> {
            cancelInTransaction(orderId = orderId, units = listOf(units[0], units[1]))
        }

        canceledUnitIds(orderId) shouldBe listOf(units[0].id)
        listedOrder(orderId).canceledUnitCount shouldBe 1
        listedOrder(orderId).canceledAmount shouldBe 1_000L
    }

    @Test
    fun `같은 수량을 두 번 넘기면 예외이고 아무것도 취소하지 않는다`() {
        val orderId = orderOf(1, product(1_000) to 2)
        val unit = orderRepository.activeUnits(orderId).first()

        shouldThrow<InvalidDataAccessApiUsageException> {
            cancelInTransaction(orderId = orderId, units = listOf(unit, unit))
        }

        canceledUnitIds(orderId) shouldBe emptyList()
        listedOrder(orderId).canceledUnitCount shouldBe 0
    }

    @Test
    fun `다른 주문의 수량을 넘기면 예외이고 그 수량은 그대로다`() {
        val productId = product(1_000)
        val ownOrderId = orderOf(1, productId to 1)
        val otherOrderId = orderOf(2, productId to 2)
        val otherUnits = orderRepository.activeUnits(otherOrderId)

        shouldThrow<InvalidDataAccessApiUsageException> {
            cancelInTransaction(orderId = ownOrderId, units = otherUnits)
        }

        canceledUnitIds(otherOrderId) shouldBe emptyList()
        listedOrder(orderId = otherOrderId, userId = 2).canceledUnitCount shouldBe 0
        listedOrder(ownOrderId).canceledUnitCount shouldBe 0
    }

    @Test
    fun `주문 행의 카운터를 올리지 못하면 수량 취소도 함께 롤백된다`() {
        orderDatabase
            .sql(
                """
                INSERT INTO order_units (order_id, item_id, sku_id, product_id, unit_price, discount_amount, paid_amount)
                VALUES (999999, 1, 1, 1, 1000, 0, 1000)
                """.trimIndent(),
            ).update()
        val orphan = orderRepository.activeUnits(999_999).single()

        shouldThrow<InvalidDataAccessApiUsageException> {
            cancelInTransaction(orderId = 999_999, units = listOf(orphan))
        }

        canceledUnitIds(999_999) shouldBe emptyList()
    }
}
