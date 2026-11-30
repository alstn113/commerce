package com.commerce.order.ordering.application.exception

import com.commerce.order.common.application.exception.BaseException

class ProductSalesTimeoutException(cause: Throwable) : BaseException(cause = cause)
