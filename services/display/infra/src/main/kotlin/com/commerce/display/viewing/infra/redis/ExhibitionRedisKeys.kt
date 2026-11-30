package com.commerce.display.viewing.infra.redis

object ExhibitionRedisKeys {
    const val SNAPSHOT_VERSION = "v1"

    fun snapshot(exhibitionId: Long): String {
        return "display:exhibition:$SNAPSHOT_VERSION:$exhibitionId"
    }
}
