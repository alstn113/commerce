package com.commerce.catalog.ranking.domain

enum class SnapshotSaveOutcome {
    SAVED,
    LOCK_LOST,
    NEWER_EXISTS,
}
