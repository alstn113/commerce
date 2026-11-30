package com.daon.commerce.catalog.ranking.application.dto

enum class RebuildRankingResult {
    REBUILT,
    NOT_DUE,
    LOCK_NOT_ACQUIRED,
    FAILED,
}
