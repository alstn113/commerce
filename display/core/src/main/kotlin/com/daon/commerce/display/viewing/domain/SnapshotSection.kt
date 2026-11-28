package com.daon.commerce.display.viewing.domain

import java.time.Instant

data class SnapshotSection(
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val items: List<SnapshotItem>,
) {
    fun isVisibleAt(now: Instant): Boolean {
        return !now.isBefore(startAt) && now.isBefore(endAt)
    }
}
