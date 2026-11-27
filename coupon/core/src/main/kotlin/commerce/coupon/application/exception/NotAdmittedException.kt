package commerce.coupon.application.exception

class NotAdmittedException(templateId: Long, userId: Long) : BaseException("user $userId has no pass for template $templateId")
