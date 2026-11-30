package com.daon.commerce.order.reconciliation.application.dto

import java.time.LocalDate

data class ReconcileSettlementsCommand(val soldDate: LocalDate? = null)
