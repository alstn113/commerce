package com.commerce.system.support

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.ranking.domain.SoldItem
import com.sun.net.httpserver.HttpExchange
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OrderRankingStub : AutoCloseable {
    data class StubProduct(
        val productId: Long,
        val name: String,
        val price: Long,
        val status: ProductStatus = ProductStatus.ON_SALE,
    )

    data class StubOrder(val attemptId: String, val approvedAt: Instant, val items: List<SoldItem>)

    data class SalesRequest(
        val from: Instant,
        val to: Instant,
        val cursor: String?,
        val pageOrders: Int,
    )

    private val objectMapper = jacksonObjectMapper()
    private val server = StubHttpServer("order-ranking-stub")

    val products = ConcurrentHashMap<Long, StubProduct>()
    val orders = CopyOnWriteArrayList<StubOrder>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val salesRequests = CopyOnWriteArrayList<SalesRequest>()
    val rejectedTokens = server.rejectedTokens
    val url = server.url

    @Volatile var lookupGate: CountDownLatch? = null

    @Volatile var lookupStatus: Int = STATUS_OK

    @Volatile var salesStatus: Int = STATUS_OK

    @Volatile var onSalesRequest: (Int) -> Unit = {}

    init {
        server.route("/internal/v1/products") { exchange -> respondLookup(exchange) }
        server.route("/internal/v1/product-sales") { exchange -> respondSales(exchange) }
        server.start()
    }

    fun reset() {
        products.clear()
        orders.clear()
        lookupRequests.clear()
        salesRequests.clear()
        rejectedTokens.set(0)
        lookupGate?.countDown()
        lookupGate = null
        lookupStatus = STATUS_OK
        salesStatus = STATUS_OK
        onSalesRequest = {}
    }

    fun product(productId: Long, status: ProductStatus = ProductStatus.ON_SALE, price: Long = DEFAULT_PRICE) {
        products[productId] = StubProduct(productId = productId, name = "상품 $productId", price = price, status = status)
    }

    override fun close() {
        server.close()
    }

    private fun respondLookup(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val ids = query["ids"].orEmpty().split(",").filter { text -> text.isNotBlank() }.map { it.toLong() }
        lookupRequests += ids
        lookupGate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (lookupStatus != STATUS_OK) {
            server.send(exchange, lookupStatus, """{"code":"BROKEN"}""")
            return
        }
        val items = ids.mapNotNull { id -> products[id] }.map { product ->
            mapOf(
                "productId" to product.productId,
                "name" to product.name,
                "category" to "uncategorized",
                "price" to product.price,
                "stock" to STOCK,
                "status" to product.status.name,
                "version" to 1,
            )
        }
        server.send(exchange, STATUS_OK, objectMapper.writeValueAsString(mapOf("items" to items)))
    }

    private fun respondSales(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val request = SalesRequest(
            from = Instant.parse(query.getValue("from")),
            to = Instant.parse(query.getValue("to")),
            cursor = query["cursor"],
            pageOrders = query["pageOrders"]?.toInt() ?: DEFAULT_PAGE_ORDERS,
        )
        salesRequests += request
        onSalesRequest(salesRequests.size)
        if (salesStatus != STATUS_OK) {
            server.send(exchange, salesStatus, """{"code":"BROKEN"}""")
            return
        }
        val position = request.cursor?.let { cursor -> decodeCursor(cursor) }
        val page = orders
            .filter { order -> !order.approvedAt.isBefore(request.from) && order.approvedAt.isBefore(request.to) }
            .sortedWith(compareBy<StubOrder> { order -> order.approvedAt }.thenBy { order -> order.attemptId })
            .filter { order -> position == null || isAfter(order, position) }
            .take(request.pageOrders)
        val summed = page
            .flatMap { order -> order.items }
            .groupBy { item -> item.productId }
            .map { (productId, items) -> mapOf("productId" to productId, "quantity" to items.sumOf { it.quantity }) }
            .sortedBy { item -> item["productId"] as Long }
        val nextCursor = if (page.size == request.pageOrders) encodeCursor(page.last()) else null
        val body = objectMapper.writeValueAsString(mapOf("items" to summed, "nextCursor" to nextCursor))
        server.send(exchange, STATUS_OK, body)
    }

    private fun isAfter(order: StubOrder, position: Pair<Instant, String>): Boolean {
        return order.approvedAt.isAfter(position.first) ||
            (order.approvedAt == position.first && order.attemptId > position.second)
    }

    private fun encodeCursor(order: StubOrder): String {
        val text = "${order.approvedAt}|${order.attemptId}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    private fun decodeCursor(cursor: String): Pair<Instant, String> {
        val text = String(Base64.getUrlDecoder().decode(cursor), Charsets.UTF_8)
        return Instant.parse(text.substringBefore('|')) to text.substringAfter('|')
    }

    companion object {
        const val STATUS_OK = 200
        const val DEFAULT_PRICE = 10_000L
        private const val STOCK = 5
        private const val GATE_TIMEOUT_SECONDS = 30L
        private const val DEFAULT_PAGE_ORDERS = 2_000
    }
}
