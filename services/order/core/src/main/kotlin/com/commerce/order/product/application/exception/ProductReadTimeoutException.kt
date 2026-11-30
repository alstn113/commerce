package com.commerce.order.product.application.exception

import com.commerce.order.common.application.exception.BaseException

class ProductReadTimeoutException(cause: Throwable) : BaseException(cause = cause)
