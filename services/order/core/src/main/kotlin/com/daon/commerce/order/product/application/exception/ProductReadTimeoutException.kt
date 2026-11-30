package com.daon.commerce.order.product.application.exception

import com.daon.commerce.order.common.application.exception.BaseException

class ProductReadTimeoutException(cause: Throwable) : BaseException(cause = cause)
