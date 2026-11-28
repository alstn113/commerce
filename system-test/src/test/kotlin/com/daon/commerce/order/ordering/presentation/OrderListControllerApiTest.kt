package com.daon.commerce.order.ordering.presentation

import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.system.support.AbstractApiTest
import com.daon.commerce.system.support.HttpResult
import com.daon.commerce.system.support.TestTokens
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant

class OrderListControllerApiTest : AbstractApiTest() {
    @Suppress("UNCHECKED_CAST")
    private fun itemsOf(response: HttpResult): List<Map<String, Any?>> {
        return response.map["items"] as List<Map<String, Any?>>
    }

    private fun orderIdsOf(response: HttpResult): List<Long> {
        return itemsOf(response).map { item -> (item["orderId"] as Number).toLong() }
    }

    private fun nextBeforeOf(response: HttpResult): Long? {
        return (response.map["nextBefore"] as Number?)?.toLong()
    }

    private fun ordersOf(userId: Long, count: Int): List<Long> {
        val productId = product(1_000)
        return (1..count).map { orderOf(userId, productId to 1) }
    }

    @Test
    fun `토큰이 없으면 401과 UNAUTHORIZED를 준다`() {
        val response = orderApi.get("/orders")

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `만료된 토큰은 401과 UNAUTHORIZED를 준다`() {
        val issuedAt = Clock.systemUTC().instant().minus(Duration.ofHours(1))
        val expired = TestTokens.issue(userId = 1, issuedAt = issuedAt)

        val response = orderApi.withToken(expired).get("/orders")

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `형식이나 범위가 틀린 쿼리는 400과 INVALID_ORDER_LIST_QUERY를 준다`() {
        val badQueries = listOf(
            "size=0",
            "size=-1",
            "size=51",
            "size=abc",
            "size=2147483648",
            "before=0",
            "before=-5",
            "before=abc",
            "before=9223372036854775808",
            "status=UNKNOWN",
            "status=paid",
        )

        badQueries.forEach { query ->
            val response = orderApi.asUser(1).get("/orders?$query")
            "$query -> ${response.status}" shouldBe "$query -> 400"
            response.map["code"] shouldBe "INVALID_ORDER_LIST_QUERY"
            response.map.keys shouldBe setOf("code")
        }
    }

    @Test
    fun `size를 생략하면 20개이고 1과 50은 허용한다`() {
        val orderIds = ordersOf(userId = 1, count = 21)

        val byDefault = orderApi.asUser(1).get("/orders")
        byDefault.status shouldBe 200
        orderIdsOf(byDefault) shouldContainExactly orderIds.reversed().take(20)
        nextBeforeOf(byDefault) shouldBe orderIds[1]

        val smallest = orderApi.asUser(1).get("/orders?size=1")
        smallest.status shouldBe 200
        orderIdsOf(smallest) shouldContainExactly listOf(orderIds.last())
        nextBeforeOf(smallest) shouldBe orderIds.last()

        val largest = orderApi.asUser(1).get("/orders?size=50")
        largest.status shouldBe 200
        orderIdsOf(largest) shouldContainExactly orderIds.reversed()
        nextBeforeOf(largest) shouldBe null
    }

    @Test
    fun `nextBefore로 이어 읽으면 중복과 누락 없이 모두 읽는다`() {
        val orderIds = ordersOf(userId = 1, count = 5)
        val read = mutableListOf<Long>()
        var before: Long? = null
        do {
            val query = if (before == null) "size=2" else "size=2&before=$before"
            val page = orderApi.asUser(1).get("/orders?$query")
            page.status shouldBe 200
            read += orderIdsOf(page)
            before = nextBeforeOf(page)
        } while (before != null)

        read shouldContainExactly orderIds.reversed()
    }

    @Test
    fun `before는 1이어도 되고 그 주문 자신은 빼고 더 오래된 것만 준다`() {
        val orderIds = ordersOf(userId = 1, count = 3)

        val oldest = orderApi.asUser(1).get("/orders?before=1")
        oldest.status shouldBe 200
        itemsOf(oldest) shouldBe emptyList()
        nextBeforeOf(oldest) shouldBe null

        val beforeNewest = orderApi.asUser(1).get("/orders?before=${orderIds[2]}")
        orderIdsOf(beforeNewest) shouldContainExactly listOf(orderIds[1], orderIds[0])
    }

    @Test
    fun `빈 값은 생략과 같고 같은 이름을 두 번 보내면 첫 값만 쓴다`() {
        val orderIds = ordersOf(userId = 1, count = 3)

        orderIdsOf(orderApi.asUser(1).get("/orders?size=&before=&status=")) shouldContainExactly
            orderIds.reversed()
        orderIdsOf(orderApi.asUser(1).get("/orders?size=1&size=3")) shouldContainExactly listOf(orderIds[2])
        orderIdsOf(orderApi.asUser(1).get("/orders?before=${orderIds[1]}&before=${orderIds[2]}")) shouldContainExactly
            listOf(orderIds[0])
    }

    @Test
    fun `상태로 거르고 필드 이름과 타입이 계약대로다`() {
        val productId = product(price = 10_000, name = "내 상품")
        val orderId = orderOf(1, productId to 2)

        val response = orderApi.asUser(1).get("/orders?status=PENDING")

        response.status shouldBe 200
        response.map.keys shouldBe setOf("items", "nextBefore")
        response.map.containsKey("nextBefore") shouldBe true
        response.map["nextBefore"] shouldBe null
        val item = itemsOf(response).single()
        item.keys shouldBe setOf(
            "orderId",
            "status",
            "totalAmount",
            "discountAmount",
            "paidAmount",
            "canceledAmount",
            "canceledUnitCount",
            "itemCount",
            "representativeName",
            "createdAt",
        )
        (item["orderId"] as Number).toLong() shouldBe orderId
        item["status"] shouldBe "PENDING"
        (item["totalAmount"] as Number).toLong() shouldBe 20_000L
        (item["discountAmount"] as Number).toLong() shouldBe 0L
        (item["paidAmount"] as Number).toLong() shouldBe 20_000L
        (item["canceledAmount"] as Number).toLong() shouldBe 0L
        item["canceledUnitCount"] shouldBe 0
        item["itemCount"] shouldBe 1
        item["representativeName"] shouldBe "내 상품"
        Instant.parse(item["createdAt"] as String)
        orderApi.asUser(1).get("/orders?status=PAID").map shouldBe
            mapOf("items" to emptyList<Any?>(), "nextBefore" to null)
    }

    @Test
    fun `주문이 없으면 빈 items와 명시적 null 커서를 준다`() {
        val response = orderApi.asUser(1).get("/orders")

        response.status shouldBe 200
        response.map shouldBe mapOf("items" to emptyList<Any?>(), "nextBefore" to null)
    }

    @Test
    fun `남의 주문은 위조 헤더와 userId와 before를 보내도 나오지 않는다`() {
        val mine = ordersOf(userId = 1, count = 2)
        val others = ordersOf(userId = 2, count = 2)

        orderIdsOf(orderApi.asUser(1).get("/orders")) shouldContainExactly mine.reversed()
        orderIdsOf(orderApi.asUser(2).get("/orders")) shouldContainExactly others.reversed()
        val probing = orderApi
            .asUser(1)
            .withHeader("X-User-Id", "2")
            .get("/orders?userId=2&before=${others.last() + 1}&size=50")
        probing.status shouldBe 200
        orderIdsOf(probing) shouldContainExactly mine.reversed()
        orderApi.withHeader("X-User-Id", "2").get("/orders").status shouldBe 401
        orderIdsOf(orderApi.asUser(3).get("/orders")) shouldBe emptyList()
    }

    @Test
    fun `상세는 기존 필드를 그대로 두고 items만 더하며 남의 주문은 404다`() {
        val productId = product(price = 10_000, name = "상세 상품")
        val orderId = orderOf(1, productId to 2)
        val units = getOrderService(OrderQuery(orderId = orderId)).units

        val response = orderApi.asUser(1).get("/orders/$orderId")

        response.status shouldBe 200
        val body = response.map
        body.keys shouldBe setOf(
            "orderId",
            "userId",
            "status",
            "totalAmount",
            "discountAmount",
            "paidAmount",
            "activeAttemptId",
            "couponResult",
            "items",
            "units",
            "attempts",
        )
        (body["orderId"] as Number).toLong() shouldBe orderId
        body["userId"] shouldBe 1
        body["status"] shouldBe "PENDING"
        body["totalAmount"] shouldBe 20_000
        body["discountAmount"] shouldBe 0
        body["paidAmount"] shouldBe 20_000
        body["activeAttemptId"] shouldBe null
        body["couponResult"] shouldBe null
        body["attempts"] shouldBe emptyList<Any?>()
        @Suppress("UNCHECKED_CAST")
        val unitBodies = body["units"] as List<Map<String, Any?>>
        unitBodies.map { unit -> unit.keys } shouldBe List(2) {
            setOf("unitId", "itemId", "unitPrice", "discount", "paid", "canceled")
        }
        unitBodies.map { unit -> (unit["unitId"] as Number).toLong() } shouldBe units.map { unit -> unit.unitId }
        unitBodies.map { unit -> unit["paid"] } shouldBe listOf(10_000, 10_000)
        unitBodies.map { unit -> unit["canceled"] } shouldBe listOf(false, false)
        @Suppress("UNCHECKED_CAST")
        val itemBody = (body["items"] as List<Map<String, Any?>>).single()
        itemBody.keys shouldBe setOf("itemId", "productId", "productName", "unitPrice", "quantity")
        (itemBody["productId"] as Number).toLong() shouldBe productId
        itemBody["productName"] shouldBe "상세 상품"
        itemBody["unitPrice"] shouldBe 10_000
        itemBody["quantity"] shouldBe 2
        orderApi.asUser(2).get("/orders/$orderId").status shouldBe 404
    }
}
