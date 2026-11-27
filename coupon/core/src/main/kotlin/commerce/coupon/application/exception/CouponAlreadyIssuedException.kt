package commerce.coupon.application.exception

class CouponAlreadyIssuedException(val userCouponId: Long) : BaseException("already issued $userCouponId")
