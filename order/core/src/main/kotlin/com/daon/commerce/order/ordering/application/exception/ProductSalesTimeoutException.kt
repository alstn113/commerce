package com.daon.commerce.order.ordering.application.exception

import com.daon.commerce.order.common.application.exception.BaseException

class ProductSalesTimeoutException(cause: Throwable) : BaseException(cause = cause)
