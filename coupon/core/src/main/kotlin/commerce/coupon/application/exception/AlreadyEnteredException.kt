package commerce.coupon.application.exception

class AlreadyEnteredException(templateId: Long, userId: Long) : BaseException("user $userId already entered template $templateId")
