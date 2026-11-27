package commerce.notification.infra.persistence.repository

import commerce.notification.infra.persistence.entity.NotificationEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface NotificationJpaRepository : JpaRepository<NotificationEntity, Long> {
    fun findByUserIdOrderById(userId: Long): List<NotificationEntity>

    // 상태별 두 쿼리: OR 하나로 쓰면 PK를 처음부터 훑습니다(ix_status_id).
    @Query(
        nativeQuery = true,
        value = "SELECT * FROM notifications WHERE status = 'SENDING' AND lease_until <= :now ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED",
    )
    fun lockExpiredLeases(now: Instant, limit: Int): List<NotificationEntity>

    @Query(
        nativeQuery = true,
        value = "SELECT * FROM notifications WHERE status = 'PENDING' AND next_attempt_at <= :now ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED",
    )
    fun lockDuePending(now: Instant, limit: Int): List<NotificationEntity>

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM notifications WHERE status IN ('SENT', 'DEAD') AND next_attempt_at < :before LIMIT :limit")
    fun purgeFinished(before: Instant, limit: Int): Int
}
