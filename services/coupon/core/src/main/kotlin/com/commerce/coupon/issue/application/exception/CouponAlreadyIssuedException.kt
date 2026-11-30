package com.commerce.coupon.issue.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class CouponAlreadyIssuedException(val userCouponId: Long) : BaseException("already issued $userCouponId")
