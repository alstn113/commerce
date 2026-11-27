package com.daon.commerce.coupon.common.application.exception

class CouponSoldOutException(templateId: Long) : BaseException("template $templateId sold out")
