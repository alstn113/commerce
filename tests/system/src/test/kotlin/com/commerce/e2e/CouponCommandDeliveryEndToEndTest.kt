package com.commerce.e2e

import com.commerce.e2e.steps.Account
import com.commerce.e2e.steps.AccountSteps
import com.commerce.e2e.steps.CartSteps
import com.commerce.e2e.steps.CouponSteps
import com.commerce.e2e.steps.OrderSteps
import com.commerce.e2e.steps.PaymentPreparation
import com.commerce.e2e.steps.PaymentSteps
import com.commerce.e2e.steps.Product
import com.commerce.e2e.steps.ProductSteps
import com.commerce.support.Http
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.sql.ResultSet

class CouponCommandDeliveryEndToEndTest {
    private val gateway = Http { E2eEnv.gatewayUrl }
    private val accountSteps = AccountSteps(gateway)
    private val productSteps = ProductSteps()
    private val couponSteps = CouponSteps()
    private val cartSteps = CartSteps()
    private val orderSteps = OrderSteps()
    private val paymentSteps = PaymentSteps(gateway)

    private data class Reserved(
        val account: Account,
        val couponId: Long,
        val orderId: Long,
        val preparation: PaymentPreparation,
    ) {
        val usageId = "${preparation.attemptId}_$couponId"
    }

    @Test
    fun `쿠폰 서비스가 죽은 동안 쌓인 명령은 중복되어도 복구되면 쿠폰 상태와 사건이 정확히 한 번씩 반영된다`() {
        val admin = accountSteps.register(admin = true)
        val templateId = couponSteps.createFixedAmountTemplate(admin, discount = 3_000)
        val product = productSteps.create(admin = admin, price = 20_000)
        val restored = reserved(templateId, product)
        val confirmed = reserved(templateId, product)
        val released = reserved(templateId, product)
        val orderIds = listOf(restored, confirmed, released).map { reserved -> reserved.orderId }

        E2eEnv.coupon.stop()
        try {
            confirm(restored)
            confirm(confirmed)
            orderSteps.cancel(account = restored.account, orderId = restored.orderId)
            decline(released)
            eventually(timeoutMillis = RESEND_TIMEOUT_MILLIS) {
                commandAttempts(orderIds).size shouldBe COMMAND_COUNT
                commandAttempts(orderIds).all { attempts -> attempts >= 2 } shouldBe true
            }
        } finally {
            E2eEnv.coupon.start().awaitStarted()
        }

        eventually(timeoutMillis = RECOVERY_TIMEOUT_MILLIS) {
            commandStatuses(orderIds) shouldBe List(COMMAND_COUNT) { "DONE" }
        }
        couponSteps.status(restored.account, restored.couponId) shouldBe "ISSUED"
        couponSteps.status(confirmed.account, confirmed.couponId) shouldBe "USED"
        couponSteps.status(released.account, released.couponId) shouldBe "ISSUED"
        commandLogCount(restored.usageId, CONFIRM_SEQUENCE) shouldBe 1
        commandLogCount(restored.usageId, RESTORE_SEQUENCE) shouldBe 1
        commandLogCount(confirmed.usageId, CONFIRM_SEQUENCE) shouldBe 1
        orderSteps.couponResult(restored.account, restored.orderId) shouldBe "RESTORED"
        compensatedEvents(restored.orderId) shouldBe 0
    }

    private fun reserved(templateId: Long, product: Product): Reserved {
        val account = accountSteps.register()
        val couponId = couponSteps.issue(account, templateId)
        cartSteps.add(account = account, product = product, quantity = 1)
        val (orderId, preparation) = orderSteps.place(account, couponId, product)
        return Reserved(account, couponId, orderId, preparation)
    }

    private fun confirm(reserved: Reserved) {
        paymentSteps
            .confirm(
                account = reserved.account,
                orderId = reserved.orderId,
                preparation = reserved.preparation,
                paymentKey = paymentSteps.authenticateAtCheckout(reserved.preparation),
            ).status shouldBe 200
    }

    // 만료 배치를 기다리지 않고 같은 해제 명령을 바로 쌓는다. 만료가 해제 명령을 남기는 것은 order의 ExpireUnpaidOrdersServiceIT와 CommerceEndToEndTest가 본다
    private fun decline(reserved: Reserved) {
        E2eEnv.fakePg.inject("DECLINE")
        paymentSteps
            .confirm(
                account = reserved.account,
                orderId = reserved.orderId,
                preparation = reserved.preparation,
                paymentKey = paymentSteps.authenticateAtCheckout(reserved.preparation),
            ).status shouldBe 402
    }

    private fun commandAttempts(orderIds: List<Long>): List<Int> {
        return queryOrders(
            orderIds,
            "SELECT attempts FROM coupon_usage_commands WHERE order_id IN (%s) ORDER BY id",
        ) { resultSet ->
            resultSet.getInt(1)
        }
    }

    private fun commandStatuses(orderIds: List<Long>): List<String> {
        return queryOrders(
            orderIds,
            "SELECT status FROM coupon_usage_commands WHERE order_id IN (%s) ORDER BY id",
        ) { resultSet ->
            resultSet.getString(1)
        }
    }

    private fun compensatedEvents(orderId: Long): Int {
        return count(
            "order_db",
            "SELECT COUNT(*) FROM order_outbox_events WHERE order_id = ? AND type = 'COUPON_COMPENSATED'",
            orderId,
        )
    }

    private fun commandLogCount(usageId: String, sequence: Int): Int {
        return count(
            "coupon_db",
            "SELECT COUNT(*) FROM coupon_usage_command_results WHERE usage_id = ? AND sequence = ?",
            usageId,
            sequence,
        )
    }

    private fun <T> queryOrders(orderIds: List<Long>, sql: String, read: (ResultSet) -> T): List<T> {
        return DriverManager.getConnection(E2eEnv.url("order_db"), "root", "root").use { connection ->
            connection.prepareStatement(sql.replace("%s", orderIds.joinToString(",") { "?" })).use { statement ->
                orderIds.forEachIndexed { index, orderId -> statement.setLong(index + 1, orderId) }
                statement.executeQuery().use { resultSet ->
                    generateSequence { if (resultSet.next()) read(resultSet) else null }.toList()
                }
            }
        }
    }

    private fun count(database: String, sql: String, vararg parameters: Any): Int {
        return DriverManager.getConnection(E2eEnv.url(database), "root", "root").use { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, parameter -> statement.setObject(index + 1, parameter) }
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }
    }

    companion object {
        private const val COMMAND_COUNT = 4
        private const val CONFIRM_SEQUENCE = 2
        private const val RESTORE_SEQUENCE = 3
        private const val RESEND_TIMEOUT_MILLIS = 120_000L
        private const val RECOVERY_TIMEOUT_MILLIS = 90_000L
    }
}
