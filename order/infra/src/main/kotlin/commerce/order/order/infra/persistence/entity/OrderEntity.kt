package commerce.order.order.infra.persistence.entity

import commerce.order.order.domain.Order
import commerce.order.order.domain.OrderStatus
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "orders")
class OrderEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var userId: Long,
    var status: String,
    var totalAmount: Long,
    var discountAmount: Long = 0,
    var paidAmount: Long,
    var activeAttemptId: String? = null,
    var payDeadline: Instant,
    var createdAt: Instant,
    var cancelCompletedAt: Instant? = null,
    var cancelFault: String? = null,
    var couponResult: String? = null,
) {
    fun toDomain(): Order {
        return Order(
            id = checkNotNull(id) { "order not persisted" },
            userId = userId,
            status = OrderStatus.valueOf(status),
            total = totalAmount,
            payDeadline = payDeadline,
        )
    }
}
