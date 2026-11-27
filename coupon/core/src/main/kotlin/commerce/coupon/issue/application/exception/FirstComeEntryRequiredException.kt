package commerce.coupon.issue.application.exception

import commerce.coupon.common.application.exception.BaseException

class FirstComeEntryRequiredException(templateId: Long) : BaseException("template $templateId is first-come")
