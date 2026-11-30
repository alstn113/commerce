package com.commerce.order.ordering.application.exception

import com.commerce.order.common.application.exception.BaseException

class OrderListTimeoutException(cause: Throwable) : BaseException(cause = cause)
