package com.daon.commerce.order.payment.infra.tosspayments

class TossPaymentsApiException(
    val httpStatus: Int,
    val code: String,
) : RuntimeException("$httpStatus $code")
