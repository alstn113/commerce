package commerce.coupon.application.exception

class FirstComeEntryRequiredException(templateId: Long) : BaseException("template $templateId is first-come")
