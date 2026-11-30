package com.commerce.coupon.common.presentation.api.dto

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ErrorResponse(val code: String, val userCouponId: Long? = null, val field: String? = null)
