package com.commerce.coupon.issue.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class TemplateNotFoundException(templateId: Long) : BaseException("template $templateId")
