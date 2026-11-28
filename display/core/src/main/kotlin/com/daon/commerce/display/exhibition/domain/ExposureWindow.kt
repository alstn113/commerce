package com.daon.commerce.display.exhibition.domain

import java.time.Instant

class ExposureWindow(val startAt: Instant, val endAt: Instant) {
    fun contains(other: ExposureWindow): Boolean {
        return !other.startAt.isBefore(startAt) && !other.endAt.isAfter(endAt)
    }

    companion object {
        fun merge(windows: List<ExposureWindow>): List<ExposureWindow> {
            val merged = mutableListOf<ExposureWindow>()
            windows.sortedBy { window -> window.startAt }.forEach { window ->
                val last = merged.lastOrNull()
                if (last != null && !window.startAt.isAfter(last.endAt)) {
                    merged[merged.lastIndex] = ExposureWindow(last.startAt, maxOf(last.endAt, window.endAt))
                } else {
                    merged.add(window)
                }
            }
            return merged
        }
    }
}
