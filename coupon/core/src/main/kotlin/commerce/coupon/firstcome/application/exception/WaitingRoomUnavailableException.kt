package commerce.coupon.firstcome.application.exception

import commerce.coupon.common.application.exception.BaseException

class WaitingRoomUnavailableException(cause: Throwable) : BaseException("waiting room unavailable", cause)
