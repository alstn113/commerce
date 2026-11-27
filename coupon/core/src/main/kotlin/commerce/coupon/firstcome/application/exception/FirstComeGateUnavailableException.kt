package commerce.coupon.firstcome.application.exception

import commerce.coupon.common.application.exception.BaseException

class FirstComeGateUnavailableException(cause: Throwable) : BaseException("first-come gate unavailable", cause)
