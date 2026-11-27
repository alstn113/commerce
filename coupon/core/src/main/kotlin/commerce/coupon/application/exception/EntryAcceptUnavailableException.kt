package commerce.coupon.application.exception

class EntryAcceptUnavailableException(cause: Throwable) : BaseException("first-come entry could not be recorded", cause)
