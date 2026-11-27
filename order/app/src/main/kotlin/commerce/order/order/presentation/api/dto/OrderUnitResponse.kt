package commerce.order.order.presentation.api.dto

import commerce.order.order.application.dto.OrderUnitView

data class OrderUnitResponse(val unitId: Long, val itemId: Long, val unitPrice: Long, val discount: Long, val paid: Long, val canceled: Boolean) {
    companion object {
        fun from(view: OrderUnitView) = OrderUnitResponse(
            unitId = view.unitId,
            itemId = view.itemId,
            unitPrice = view.unitPrice,
            discount = view.discount,
            paid = view.paid,
            canceled = view.canceled,
        )
    }
}
