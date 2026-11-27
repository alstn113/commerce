package commerce.coupon.firstcome.application.exception

import commerce.coupon.common.application.exception.BaseException

class NotFirstComeException(templateId: Long) : BaseException("template $templateId is not an open first-come event")
