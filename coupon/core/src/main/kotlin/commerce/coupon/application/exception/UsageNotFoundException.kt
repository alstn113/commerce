package commerce.coupon.application.exception

class UsageNotFoundException(usageId: String?, paymentAttemptId: String?) : BaseException("usage $usageId attempt $paymentAttemptId")
