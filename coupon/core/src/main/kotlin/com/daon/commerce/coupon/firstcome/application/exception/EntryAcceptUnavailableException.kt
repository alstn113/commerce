package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class EntryAcceptUnavailableException(cause: Throwable) : BaseException("first-come entry could not be recorded", cause)
