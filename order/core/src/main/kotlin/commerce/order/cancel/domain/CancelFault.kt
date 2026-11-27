package commerce.order.cancel.domain

enum class CancelFault(val pgReason: String) {
    CUSTOMER("고객 요청"),
    SELLER("판매자 사정"),
}
