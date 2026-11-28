package com.daon.commerce.system.support

import java.time.Instant

data class SectionFixture(
    val productIds: List<Long>,
    val title: String = "신상품",
    val status: String = "PUBLISHED",
    val startAt: Instant = DisplayFixtures.PAGE_START,
    val endAt: Instant = DisplayFixtures.PAGE_END,
)
