package commerce.order.payment.presentation.api

import commerce.order.payment.infra.tosspayments.FakeTossPayments
import commerce.order.payment.infra.tosspayments.TossPaymentsClient
import commerce.order.payment.presentation.api.dto.DevAuthenticateRequest
import commerce.order.payment.presentation.api.dto.DevConsistencyResponse
import commerce.order.payment.presentation.api.dto.DevPaymentKeyResponse
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ConditionalOnProperty("commerce.dev-endpoints", havingValue = "true")
class DevController(
    private val tossPaymentsClient: TossPaymentsClient,
    private val jdbcClient: JdbcClient,
) {
    @PostMapping("/dev/toss/authenticate")
    fun authenticate(@RequestBody request: DevAuthenticateRequest): DevPaymentKeyResponse {
        val paymentKey = fakeTossPayments().authenticate(
            orderId = request.orderId,
            amount = request.amount,
        )
        return DevPaymentKeyResponse(paymentKey)
    }

    @GetMapping("/dev/consistency")
    fun consistency(): DevConsistencyResponse {
        return DevConsistencyResponse(
            orders = countByStatus("SELECT status, COUNT(*) FROM orders GROUP BY status"),
            attempts = countByStatus("SELECT status, COUNT(*) FROM payment_attempts GROUP BY status"),
            outboxPending = count("SELECT COUNT(*) FROM outbox WHERE status = 'PENDING'"),
            outboxFailed = count("SELECT COUNT(*) FROM outbox WHERE status = 'FAILED'"),
            stockMismatch = count(STOCK_MISMATCH_SQL),
            paidWithoutApproval = count(PAID_WITHOUT_APPROVAL_SQL),
            fakePgConfirmCalls = fakeTossPayments().confirmCalls.get(),
        )
    }

    private fun fakeTossPayments(): FakeTossPayments {
        return tossPaymentsClient as FakeTossPayments
    }

    private fun count(sql: String): Long {
        return jdbcClient.sql(sql).query(Long::class.java).single()
    }

    private fun countByStatus(sql: String): Map<String, Long> {
        return jdbcClient
            .sql(sql)
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getLong(2) }
            .list()
            .toMap()
    }

    companion object {
        const val STOCK_MISMATCH_SQL = """
            SELECT COUNT(*) FROM products product
            WHERE product.stock + (
                SELECT COUNT(*) FROM order_units order_unit
                JOIN orders customer_order ON customer_order.id = order_unit.order_id
                WHERE order_unit.product_id = product.id
                  AND order_unit.canceled_at IS NULL
                  AND customer_order.status IN ('PENDING','PAYING','PAID','HOLD')
            ) <> CAST(product.name AS UNSIGNED)
        """
        const val PAID_WITHOUT_APPROVAL_SQL = """
            SELECT COUNT(*) FROM orders customer_order
            JOIN payment_attempts attempt ON attempt.id = customer_order.active_attempt_id
            WHERE customer_order.status = 'PAID' AND attempt.status <> 'APPROVED'
        """
    }
}
