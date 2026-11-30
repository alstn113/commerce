package com.commerce.order.payment.presentation.api

import com.commerce.order.payment.application.DevPaymentGatewayControl
import com.commerce.order.payment.presentation.api.dto.DevAuthenticateRequest
import com.commerce.order.payment.presentation.api.dto.DevCanceledAmountResponse
import com.commerce.order.payment.presentation.api.dto.DevConsistencyResponse
import com.commerce.order.payment.presentation.api.dto.DevFaultRequest
import com.commerce.order.payment.presentation.api.dto.DevPaymentKeyResponse
import com.commerce.order.payment.presentation.api.dto.DevPendingFaultsResponse
import org.springframework.context.annotation.Profile
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// 왜: @Profile을 둘 이상 겹치면 하나만 맞아도 뜨므로 @ApiOnly와 나란히 쓰지 않고 한 식으로 적음
@RestController
@Profile("(local | test) & (api | !worker)")
class DevController(
    private val devPaymentGatewayControl: DevPaymentGatewayControl,
    private val jdbcClient: JdbcClient,
) {
    @PostMapping("/dev/toss/authenticate")
    fun authenticate(@RequestBody request: DevAuthenticateRequest): ResponseEntity<DevPaymentKeyResponse> {
        val paymentKey = devPaymentGatewayControl.authenticate(
            orderId = request.orderId,
            amount = request.amount,
        )
        val response = DevPaymentKeyResponse(paymentKey)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PostMapping("/dev/toss/faults")
    fun injectFault(@RequestBody request: DevFaultRequest): ResponseEntity<DevPendingFaultsResponse> {
        val response = DevPendingFaultsResponse(devPaymentGatewayControl.injectDevFault(request.fault))
        return ResponseEntity
            .ok()
            .body(response)
    }

    @GetMapping("/dev/toss/faults")
    fun pendingFaults(): ResponseEntity<DevPendingFaultsResponse> {
        val response = DevPendingFaultsResponse(devPaymentGatewayControl.pendingDevFaults())
        return ResponseEntity
            .ok()
            .body(response)
    }

    @GetMapping("/dev/toss/payments/{orderId}")
    fun payment(@PathVariable orderId: String): ResponseEntity<DevCanceledAmountResponse> {
        val response = DevCanceledAmountResponse(devPaymentGatewayControl.canceledAmount(orderId))
        return ResponseEntity
            .ok()
            .body(response)
    }

    @GetMapping("/dev/consistency")
    fun consistency(@RequestParam(required = false) initialStock: Long?): ResponseEntity<DevConsistencyResponse> {
        val response = DevConsistencyResponse(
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
            fakePgConfirmCalls = devPaymentGatewayControl.confirmCallCount(),
        )
        return ResponseEntity
            .ok()
            .body(response)
    }

    private fun count(sql: String): Long {
        return jdbcClient
            .sql(sql)
            .query(Long::class.java)
            .single()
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
