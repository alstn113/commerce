package commerce.order.outbox.infra.coupon

import commerce.order.outbox.infra.coupon.dto.CouponResponse

/** 쿠폰 서비스 내부 API의 전송 계층(경로·본문·상태 코드). 해석은 HttpCouponAdapter가 합니다. 테스트는 여기에 장애를 끼웁니다. */
interface CouponHttp {
    fun post(path: String, body: Map<String, Any?>): CouponResponse
    fun get(path: String): CouponResponse
}
