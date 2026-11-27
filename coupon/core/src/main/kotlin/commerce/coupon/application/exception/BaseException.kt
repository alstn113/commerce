package commerce.coupon.application.exception

sealed class BaseException(message: String? = null, cause: Throwable? = null) : RuntimeException(message, cause)
