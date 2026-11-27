package commerce.coupon.common.infra.persistence.entity

import commerce.coupon.common.application.dto.CouponOwner
import commerce.coupon.common.application.dto.StoredUserCouponResult
import commerce.coupon.common.domain.UserCouponStatus
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "user_coupons")
class UserCouponEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var userId: Long,
    var templateId: Long,
    var status: String,
    var holderAttemptId: String?,
    var expiresAt: Instant,
    var source: String,
    var issueKey: String?,
    var sourceUsageId: String?,
    var issuedAt: Instant,
) {
    fun toOwner(): CouponOwner {
        return CouponOwner(userId = userId, templateId = templateId, expiresAt = expiresAt)
    }

    fun toResult(): StoredUserCouponResult {
        return StoredUserCouponResult(
            id = checkNotNull(id) { "user coupon not persisted" },
            templateId = templateId,
            status = UserCouponStatus.valueOf(status),
            holderAttemptId = holderAttemptId,
            expiresAt = expiresAt,
            source = source,
        )
    }
}
