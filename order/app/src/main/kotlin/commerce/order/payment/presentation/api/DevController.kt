package commerce.order.payment.presentation.api

import commerce.order.payment.infra.toss.FakeTossPayments
import commerce.order.payment.infra.toss.TossPaymentsClient
import commerce.order.payment.presentation.api.dto.DevAuthenticateRequest
import commerce.order.payment.presentation.api.dto.DevConsistencyResponse
import commerce.order.payment.presentation.api.dto.DevPaymentKeyResponse
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// shortcut: 측정 전용이라 presentation이 infra(가짜 토스·JDBC)를 직접 씁니다. LayerRuleTest 허용 목록에 이 파일만 있습니다.
/** 부하 측정 전용: 브라우저 결제창 대신 가짜 토스에서 인증을 마치고 paymentKey를 받습니다. 운영에는 없음. */
@RestController
@ConditionalOnProperty("commerce.dev-endpoints", havingValue = "true")
class DevController(private val pg: TossPaymentsClient, private val db: JdbcClient) {
    @PostMapping("/dev/toss/authenticate")
    fun authenticate(@RequestBody r: DevAuthenticateRequest) = DevPaymentKeyResponse((pg as FakeTossPayments).authenticate(r.orderId, r.amount))

    /** 측정 뒤 정합성 조회: 어긋나면 0이 아닌 값이 나옵니다. */
    @GetMapping("/dev/consistency")
    fun consistency(): DevConsistencyResponse {
        fun q(sql: String) = db.sql(sql).query(Long::class.java).single()
        return DevConsistencyResponse(
            orders = db.sql("SELECT status, COUNT(*) c FROM orders GROUP BY status").query { rs, _ -> rs.getString(1) to rs.getLong(2) }.list().toMap(),
            attempts = db.sql("SELECT status, COUNT(*) c FROM payment_attempts GROUP BY status").query { rs, _ -> rs.getString(1) to rs.getLong(2) }.list().toMap(),
            outboxPending = q("SELECT COUNT(*) FROM outbox WHERE status = 'PENDING'"),
            outboxFailed = q("SELECT COUNT(*) FROM outbox WHERE status = 'FAILED'"),
            // 재고 + 살아 있는 주문 수량 = 처음 재고(시드가 products.name에 처음 재고를 적어 둠)
            stockMismatch = q("""SELECT COUNT(*) FROM products p WHERE p.stock + (SELECT COUNT(*) FROM order_units u JOIN orders o ON o.id = u.order_id
                 WHERE u.product_id = p.id AND u.canceled_at IS NULL AND o.status IN ('PENDING','PAYING','PAID','HOLD')) <> CAST(p.name AS UNSIGNED)"""),
            paidWithoutApproval = q("SELECT COUNT(*) FROM orders o JOIN payment_attempts a ON a.id = o.active_attempt_id WHERE o.status = 'PAID' AND a.status <> 'APPROVED'"),
            fakePgConfirmCalls = (pg as FakeTossPayments).confirmCalls.get(),
        )
    }
}
