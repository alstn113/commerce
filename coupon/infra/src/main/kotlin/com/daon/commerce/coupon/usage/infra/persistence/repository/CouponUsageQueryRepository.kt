package com.daon.commerce.coupon.usage.infra.persistence.repository

import com.daon.commerce.coupon.usage.domain.UsageStatus
import com.daon.commerce.coupon.usage.infra.persistence.entity.QCouponUsageCommandEntity
import com.daon.commerce.coupon.usage.infra.persistence.entity.QCouponUsageEntity
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class CouponUsageQueryRepository(private val jpaQueryFactory: JPAQueryFactory) {
    fun findClosedWithCommands(
        before: Instant,
        limit: Int,
    ): List<String> {
        val usage = QCouponUsageEntity.couponUsageEntity
        val command = QCouponUsageCommandEntity.couponUsageCommandEntity
        val closed = UsageStatus.entries.filter { status -> status.closed }
        val hasCommands =
            JPAExpressions
                .selectOne()
                .from(command)
                .where(command.usageId.eq(usage.usageId))
                .exists()
        return jpaQueryFactory
            .select(usage.usageId)
            .from(usage)
            .where(usage.status.`in`(closed), usage.updatedAt.lt(before), hasCommands)
            .limit(limit.toLong())
            .fetch()
    }
}
