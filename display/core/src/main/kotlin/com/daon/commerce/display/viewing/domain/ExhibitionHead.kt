package com.daon.commerce.display.viewing.domain

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import java.time.Instant

data class ExhibitionHead(
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val contentVersion: Long,
    val minServeVersion: Long,
) {
    fun isOpenAt(now: Instant): Boolean {
        return status == DisplayStatus.PUBLISHED && !now.isBefore(startAt) && now.isBefore(endAt)
    }
}
