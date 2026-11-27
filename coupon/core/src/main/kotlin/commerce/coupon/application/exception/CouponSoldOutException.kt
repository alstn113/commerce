package commerce.coupon.application.exception

class CouponSoldOutException(templateId: Long) : BaseException("template $templateId sold out")
