package com.daon.commerce.display.viewing.infra.redis

object ExhibitionRedisKeys {
    fun snapshot(exhibitionId: Long): String {
        return "display:exhibition:$exhibitionId"
    }
}
