package com.commerce.catalog.ranking.application.dto

enum class RefreshPopularSnapshotResult {
    REFRESHED,
    NOT_READY,
    NEWER_EXISTS,
    ORDER_UNAVAILABLE,
    STORAGE_UNAVAILABLE,
}
