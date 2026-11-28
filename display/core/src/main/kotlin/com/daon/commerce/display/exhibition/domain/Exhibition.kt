package com.daon.commerce.display.exhibition.domain

import java.time.Instant

data class Exhibition(
    val id: Long,
    val title: String,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val minServeVersion: Long,
    val sections: List<ExhibitionSection>,
) {
    fun narrowsExposureFrom(previous: Exhibition): Boolean {
        val after = exposure()
        return previous.exposure().any { (productId, windows) ->
            val covering = after[productId].orEmpty()
            windows.any { window -> covering.none { candidate -> candidate.contains(window) } }
        }
    }

    private fun exposure(): Map<Long, List<ExposureWindow>> {
        val windowsByProduct = mutableMapOf<Long, MutableList<ExposureWindow>>()
        sections
            .filter { section -> section.status == DisplayStatus.PUBLISHED }
            .forEach { section ->
                val windowStart = maxOf(section.startAt, startAt)
                val windowEnd = minOf(section.endAt, endAt)
                if (windowStart.isBefore(windowEnd)) {
                    section.productIds.forEach { productId ->
                        windowsByProduct
                            .getOrPut(productId) { mutableListOf() }
                            .add(ExposureWindow(windowStart, windowEnd))
                    }
                }
            }
        return windowsByProduct.mapValues { (_, windows) -> ExposureWindow.merge(windows) }
    }
}
