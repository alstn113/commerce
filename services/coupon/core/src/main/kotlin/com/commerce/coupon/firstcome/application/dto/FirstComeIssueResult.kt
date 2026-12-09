package com.commerce.coupon.firstcome.application.dto

import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus

data class FirstComeIssueResult(val status: FirstComeIssueResultStatus, val userCouponId: Long?)
