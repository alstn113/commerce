package commerce.order.application

import commerce.order.domain.CouponCommand
import commerce.order.domain.CouponReply
import commerce.order.domain.PgPayment
import commerce.order.domain.PgSettlement
import commerce.order.domain.PgTransaction
import java.time.LocalDate
import commerce.order.domain.PaymentOutcome
import commerce.order.domain.ReserveResult
import java.time.Instant
import java.util.concurrent.CompletableFuture

// 바깥 시스템 포트(쿠폰 서비스·PG·메시지 브로커). 저장소 포트는 영역별 *Ports.kt에 있습니다.

interface CouponPort {
    fun reserve(userCouponId: Long, orderId: Long, attemptId: String, userId: Long, finalOrderAmount: Long): ReserveResult
    fun send(usageId: String, command: CouponCommand): CouponReply
}

interface PaymentGatewayPort {
    /** 승인 요청(멱등키 = attemptId). */
    fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome
    /** 결론이 났으면 APPROVED/DECLINED, 아직 승인 전이면 null(같은 키로 다시 보낼 수 있음). 조회 실패는 예외. */
    fun outcomeOf(attemptId: String): PaymentOutcome?
    /** 같은 idempotencyKey면 한 번만 취소. 실패는 예외. */
    fun cancel(paymentKey: String, reason: String, amount: Long, idempotencyKey: String)

    // ---- 대사 ----
    /** 결제 한 건의 누적 상태. 없으면 null. */
    fun snapshot(attemptId: String): PgPayment?
    /** 구간의 거래를 **빠짐없이**(토스는 페이지를 끝까지 넘겨서). 거래 대사가 이 목록으로 조회를 건너뛰므로, 잘린 목록은 불일치를 숨깁니다. */
    fun transactions(from: Instant, to: Instant): List<PgTransaction>
    fun settlements(soldDate: LocalDate): List<PgSettlement>
}

interface EventPublishPort {
    /** 보내기만 하고 미래 값을 돌려줍니다. 브로커가 받으면 완료, 실패하면 예외로 완료. */
    fun publish(key: String, value: String): CompletableFuture<*>
}

/** 여러 인스턴스 중 한 대만 돌아야 하는 배치(대사·만료·재조회)를 위한 잠금. 이미 누가 돌고 있으면 block을 건너뜁니다. */
interface JobLockPort {
    /** @return block을 실행했으면 true */
    fun runAlone(name: String, block: () -> Unit): Boolean
}

/**
 * 재고 앞 거르기(로드맵 2단계). 판정은 DB이고 여기서는 "확실히 없음"만 걸러 상품 행 잠금 줄을 짧게 합니다.
 * 장애·값 없음이면 통과(true): 거르기가 멈춰도 주문은 DB가 판정합니다.
 */
interface StockGatePort {
    /** 꺼져 있으면 주문 앞 조회와 동기화를 아예 건너뜀(꺼진 게이트가 DB 조회만 늘리지 않게) */
    val enabled: Boolean get() = true
    fun take(productId: Long, quantity: Int): Boolean
    fun giveBack(productId: Long, quantity: Int)
    /** DB 재고로 덮어씀(만료·취소로 돌아온 재고, 어긋난 값을 맞춤) */
    fun sync(stocks: Map<Long, Int>)
}
