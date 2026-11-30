package com.daon.commerce.coupon.usage.presentation.api.dto

import com.fasterxml.jackson.annotation.JsonProperty

data class CommandLogRecordResponse(
    @JsonProperty("seq")
    val sequence: Int,
    val command: String,
    val status: Int,
)
