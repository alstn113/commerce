package com.commerce.coupon.common.infra.persistence.repository

import com.commerce.coupon.common.infra.persistence.entity.CouponIssuanceCounterEntity
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface CouponIssuanceCounterJpaRepository : JpaRepository<CouponIssuanceCounterEntity, Long> {
    @Query("select counter.issuedCount from CouponIssuanceCounterEntity counter where counter.templateId = :templateId")
    fun findIssuedCount(templateId: Long): Int?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select counter from CouponIssuanceCounterEntity counter where counter.templateId = :templateId")
    fun findForUpdate(templateId: Long): CouponIssuanceCounterEntity?
}
