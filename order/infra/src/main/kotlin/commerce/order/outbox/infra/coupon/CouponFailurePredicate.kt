package commerce.order.outbox.infra.coupon

import commerce.order.outbox.infra.coupon.dto.CouponResponse
import java.util.function.Predicate

class CouponFailurePredicate : Predicate<Any> {
    override fun test(result: Any): Boolean {
        if (result !is CouponResponse) {
            return false
        }
        return result.status == TOO_MANY_REQUESTS || result.status >= SERVER_ERROR
    }

    companion object {
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERROR = 500
    }
}
