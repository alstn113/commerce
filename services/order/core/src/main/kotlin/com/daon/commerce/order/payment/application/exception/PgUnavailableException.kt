package com.daon.commerce.order.payment.application.exception

import com.daon.commerce.order.common.application.exception.BaseException

class PgUnavailableException(cause: Throwable? = null) : BaseException("PG circuit open, not sent", cause)
