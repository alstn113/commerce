package com.daon.commerce.catalog.ranking.application.dto

enum class RefreshPopularSnapshotResult {
    REFRESHED,
    STILL_FRESH,
    NOT_READY,
    LOCK_NOT_ACQUIRED,
    LOCK_LOST,
    NEWER_EXISTS,
    ORDER_UNAVAILABLE,
    STORAGE_UNAVAILABLE,
}
