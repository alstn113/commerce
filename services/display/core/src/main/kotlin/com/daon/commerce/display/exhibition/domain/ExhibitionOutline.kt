package com.daon.commerce.display.exhibition.domain

import java.time.Instant

data class ExhibitionOutline(
    val id: Long,
    val title: String,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val minServeVersion: Long,
)
