package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class FirstComeGateUnavailableException(cause: Throwable) : BaseException("first-come gate unavailable", cause)
