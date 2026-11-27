package com.daon.commerce.coupon.common.infra.persistence.repository

import com.daon.commerce.coupon.common.infra.persistence.entity.UserCouponEntity
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface UserCouponJpaRepository : JpaRepository<UserCouponEntity, Long> {
    @Query("select coupon.id from UserCouponEntity coupon where coupon.issueKey = :issueKey")
    fun findIdByIssueKey(issueKey: String): Long?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select coupon from UserCouponEntity coupon where coupon.id = :id")
    fun findForUpdate(id: Long): UserCouponEntity?

    fun findAllByUserIdOrderById(userId: Long): List<UserCouponEntity>
}
