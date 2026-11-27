package com.daon.commerce.order.reconciliation.application.dto

import java.time.Instant

data class ReconcileTransactionsCommand(
    val from: Instant? = null,
    val to: Instant? = null,
)
