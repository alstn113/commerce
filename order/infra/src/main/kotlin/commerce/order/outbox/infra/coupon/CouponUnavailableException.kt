package commerce.order.outbox.infra.coupon

/** 응답을 못 받음. 쿠폰 서비스가 처리했는지 모릅니다. */
class CouponUnavailableException(cause: Throwable? = null) : RuntimeException("coupon service unavailable", cause)
