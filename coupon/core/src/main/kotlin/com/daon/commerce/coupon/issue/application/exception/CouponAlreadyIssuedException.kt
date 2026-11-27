package com.daon.commerce.coupon.issue.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class CouponAlreadyIssuedException(val userCouponId: Long) : BaseException("already issued $userCouponId")
