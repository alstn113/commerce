package commerce.coupon.issue.application.exception

import commerce.coupon.common.application.exception.BaseException

class TemplateNotFoundException(templateId: Long) : BaseException("template $templateId")
