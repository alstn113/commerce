package commerce.order.payment.domain

/** 결제 시도 한 건. id = paymentAttemptId = 토스 orderId = PG 멱등키. */
data class PaymentAttempt(val id: String, val orderId: Long, val status: AttemptStatus, val userCouponId: Long?, val usageId: String?, val discount: Long, val amount: Long?) {
    val isReady get() = status == AttemptStatus.READY

    /** 결제창 재진입: 같은 쿠폰으로 열린 READY 시도면 새로 열지 않고 이것을 돌려줍니다. */
    fun reusableFor(userCouponId: Long?) = isReady && this.userCouponId == userCouponId

    /** successUrl의 amount는 클라이언트가 바꿀 수 있으므로 서버가 저장한 금액과 대조합니다(토스 위젯 연동 가이드). */
    fun amountMatches(requested: Long) = amount == requested
}
