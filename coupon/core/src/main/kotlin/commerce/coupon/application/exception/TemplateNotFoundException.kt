package commerce.coupon.application.exception

class TemplateNotFoundException(templateId: Long) : BaseException("template $templateId")
