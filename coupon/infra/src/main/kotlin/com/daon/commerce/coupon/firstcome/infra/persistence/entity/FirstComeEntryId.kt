package com.daon.commerce.coupon.firstcome.infra.persistence.entity

import java.io.Serializable

data class FirstComeEntryId(
    val templateId: Long = 0,
    val userId: Long = 0,
) : Serializable
