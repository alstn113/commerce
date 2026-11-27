package commerce.order.order.infra.persistence.entity

import commerce.order.order.application.dto.OrderUnitView
import commerce.order.order.domain.OrderUnit
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "order_units")
class OrderUnitEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var orderId: Long,
    var itemId: Long,
    var productId: Long,
    var unitPrice: Long,
    var discount: Long = 0,
    var paid: Long,
    var canceledAt: Instant? = null,
) {
    fun toDomain() = OrderUnit(checkNotNull(id) { "order unit not persisted" }, itemId, productId, unitPrice, paid)

    fun toView() = OrderUnitView(checkNotNull(id), itemId, unitPrice, discount, paid, canceledAt != null)
}
