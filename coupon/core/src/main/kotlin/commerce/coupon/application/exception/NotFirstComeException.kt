package commerce.coupon.application.exception

class NotFirstComeException(templateId: Long) : BaseException("template $templateId is not an open first-come event")
