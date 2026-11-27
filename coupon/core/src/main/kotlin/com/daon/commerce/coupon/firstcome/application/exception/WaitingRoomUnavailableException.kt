package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class WaitingRoomUnavailableException(cause: Throwable) : BaseException("waiting room unavailable", cause)
