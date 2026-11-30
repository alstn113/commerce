package com.daon.commerce.order.payment.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.payment.infra.tosspayments.FakeTossPayments
import com.daon.commerce.order.payment.presentation.api.dto.DevAuthenticateRequest
import com.daon.commerce.order.payment.presentation.api.dto.DevConsistencyResponse
import com.daon.commerce.order.payment.presentation.api.dto.DevPaymentKeyResponse
import org.springframework.context.annotation.Profile
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
@Profile("local", "test")
class DevController(private val fakeTossPayments: FakeTossPayments, private val jdbcClient: JdbcClient) {
    @PostMapping("/dev/toss/authenticate")
    fun authenticate(@RequestBody request: DevAuthenticateRequest): DevPaymentKeyResponse {
        val paymentKey = fakeTossPayments.authenticate(
            orderId = request.orderId,
            amount = request.amount,
        )
        return DevPaymentKeyResponse(paymentKey)
    }

    @GetMapping("/dev/consistency")
    fun consistency(@RequestParam(required = false) initialStock: Long?): DevConsistencyResponse {
        return DevConsistencyResponse(
            orders = countByStatus("SELECT status, COUNT(*) FROM orders GROUP BY status"),
            attempts = countByStatus("SELECT status, COUNT(*) FROM payment_attempts GROUP BY status"),
            outboxPending = count("SELECT COUNT(*) FROM coupon_commands WHERE status = 'PENDING'"),
            outboxFailed = count("SELECT COUNT(*) FROM coupon_commands WHERE status = 'FAILED'"),
            stockMismatch = jdbcClient
                .sql(STOCK_MISMATCH_SQL)
                .param("initialStock", initialStock)
                .query(Long::class.java)
                .single(),
            productStatusMismatch = count(PRODUCT_STATUS_MISMATCH_SQL),
            paidWithoutApproval = count(PAID_WITHOUT_APPROVAL_SQL),
            fakePgConfirmCalls = fakeTossPayments.confirmCalls.get(),
        )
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
            SELECT COUNT(*) FROM skus sku
            JOIN products product ON product.id = sku.product_id
            WHERE sku.stock + (
                SELECT COUNT(*) FROM order_units order_unit
                JOIN orders customer_order ON customer_order.id = order_unit.order_id
                WHERE order_unit.sku_id = sku.id
                  AND order_unit.canceled_at IS NULL
                  AND customer_order.status IN ('PENDING','PAYING','PAID','HOLD')
            ) <> COALESCE(:initialStock, CAST(product.name AS UNSIGNED))
        """
        const val PRODUCT_STATUS_MISMATCH_SQL = """
            SELECT COUNT(*) FROM skus sku
            JOIN products product ON product.id = sku.product_id
            WHERE sku.product_status <> product.status
        """
        const val PAID_WITHOUT_APPROVAL_SQL = """
            SELECT COUNT(*) FROM orders customer_order
            LEFT JOIN payment_attempts attempt ON attempt.id = customer_order.active_attempt_id
            WHERE customer_order.status = 'PAID' AND (attempt.id IS NULL OR attempt.status <> 'APPROVED')
        """
    }
}
