package com.commerce.catalog.ranking.infra.redis

import com.commerce.catalog.ranking.domain.RankingLockName

object RankingKeys {
    const val PREFIX = "catalog:ranking:{popular}:"
    const val TEMPORARY_PREFIX = "${PREFIX}tmp:"
    const val REBUILDING = "${PREFIX}rebuilding"
    const val SNAPSHOT_VERSION = "v1"
    const val SNAPSHOT = "${PREFIX}snapshot:$SNAPSHOT_VERSION"
    const val META = "${PREFIX}meta"
    private const val PRODUCT_ID_WIDTH = 19

    fun bucket(bucket: Long): String {
        return "${PREFIX}bucket:$bucket"
    }

    fun applied(eventId: String): String {
        return "${PREFIX}applied:$eventId"
    }

    fun temporary(runId: String, bucket: Long): String {
        return "$TEMPORARY_PREFIX$runId:$bucket"
    }

    fun union(unionId: String): String {
        return "${PREFIX}union:$unionId"
    }

    fun lock(name: RankingLockName): String {
        return "${PREFIX}lock:${name.name.lowercase()}"
    }

    fun member(productId: Long): String {
        return productId.toString().padStart(PRODUCT_ID_WIDTH, '0')
    }

    fun productIdOf(member: String): Long {
        return member.toLong()
    }
}
