package com.daon.commerce.order.payment.infra.tosspayments.dto

import java.time.LocalDate

data class SettlementResponse(
    val paymentKey: String,
    val orderId: String,
    val transactionKey: String,
    val amount: Long,
    val fees: Long,
    val payOutAmount: Long,
    val soldDate: LocalDate,
)
