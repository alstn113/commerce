package com.commerce.catalog

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.ranking.domain.SoldItem
import com.commerce.support.Contracts
import com.commerce.support.StubHttpServer
import com.sun.net.httpserver.HttpExchange
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OrderStub : AutoCloseable {
    data class StubProduct(
        val productId: Long,
        val name: String,
        val category: String = "uncategorized",
        val price: Long = DEFAULT_PRICE,
        val stock: Int = DEFAULT_STOCK,
        val status: String = "ON_SALE",
        val version: Long = 1,
    )

    data class StubOrder(val attemptId: String, val approvedAt: Instant, val items: List<SoldItem>)

    data class SalesRequest(
        val from: Instant,
        val to: Instant,
        val cursor: String?,
        val pageOrders: Int,
    )

    private class Shape(val top: Set<String>, val item: Set<String>)

    private val objectMapper = jacksonObjectMapper()
    private val server = StubHttpServer("order-stub")

    val products = ConcurrentHashMap<Long, StubProduct>()
    val orders = CopyOnWriteArrayList<StubOrder>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val searchRequests = CopyOnWriteArrayList<Map<String, String>>()
    val scanRequests = CopyOnWriteArrayList<Long>()
    val salesRequests = CopyOnWriteArrayList<SalesRequest>()
    val rejectedTokens = server.rejectedTokens
    val url = server.url

    @Volatile var lookupStatus: Int = STATUS_OK

    @Volatile var lookupDelayMillis: Long = 0

    @Volatile var searchStatus: Int = STATUS_OK

    @Volatile var scanStatus: Int = STATUS_OK

    @Volatile var scanFailsFromPage: Int = Int.MAX_VALUE

    @Volatile var scanGate: CountDownLatch? = null

    @Volatile var scanGateFromRequest: Int = 1

    @Volatile var scanReached: CountDownLatch = CountDownLatch(1)

    @Volatile var salesStatus: Int = STATUS_OK

    @Volatile var onSalesRequest: (Int) -> Unit = {}

    init {
        server.route("/internal/v1/products") { exchange -> respondLookup(exchange) }
        server.route("/internal/v1/products/scan") { exchange -> respondScan(exchange) }
        server.route("/internal/v1/products/search") { exchange -> respondSearch(exchange) }
        server.route("/internal/v1/product-sales") { exchange -> respondSales(exchange) }
        server.start()
    }

    fun reset() {
        products.clear()
        orders.clear()
        lookupRequests.clear()
        searchRequests.clear()
        scanRequests.clear()
        salesRequests.clear()
        rejectedTokens.set(0)
        lookupStatus = STATUS_OK
        lookupDelayMillis = 0
        searchStatus = STATUS_OK
        scanStatus = STATUS_OK
        scanFailsFromPage = Int.MAX_VALUE
        scanGate?.countDown()
        scanGate = null
        scanGateFromRequest = 1
        scanReached = CountDownLatch(1)
        salesStatus = STATUS_OK
        onSalesRequest = {}
    }

    fun put(product: StubProduct) {
        products[product.productId] = product
    }

    fun product(productId: Long, status: ProductStatus = ProductStatus.ON_SALE, price: Long = DEFAULT_PRICE) {
        put(StubProduct(productId = productId, name = "상품 $productId", price = price, status = status.name))
    }

    override fun close() {
        server.close()
    }

    private fun respondLookup(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val ids = query["ids"]
            .orEmpty()
            .split(",")
            .filter { text -> text.isNotBlank() }
            .map { it.toLong() }
        lookupRequests += ids
        if (lookupDelayMillis > 0) {
            CountDownLatch(1).await(lookupDelayMillis, TimeUnit.MILLISECONDS)
        }
        if (lookupStatus != STATUS_OK) {
            server.send(exchange, lookupStatus, """{"code":"BROKEN"}""")
            return
        }
        sendChecked(
            exchange,
            LOOKUP_FIXTURE,
            mapOf(
                "items" to ids
                    .mapNotNull { id ->
                        products[id]
                    }.map { product -> view(product) },
            ),
        )
    }

    private fun respondScan(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val afterId = query["afterId"]?.toLong() ?: 0
        val size = query["size"]?.toInt() ?: DEFAULT_SCAN_SIZE
        scanRequests += afterId
        if (scanRequests.size >= scanGateFromRequest) {
            scanReached.countDown()
            scanGate?.await(SCAN_GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        if (scanStatus != STATUS_OK || scanRequests.size >= scanFailsFromPage) {
            server.send(exchange, STATUS_BROKEN, """{"code":"BROKEN"}""")
            return
        }
        val found = products.values.filter { product -> product.productId > afterId }.sortedBy { it.productId }
        val page = found.take(size)
        val nextAfterId = if (found.size > size) page.last().productId else null
        sendChecked(
            exchange,
            SCAN_FIXTURE,
            mapOf(
                "items" to page.map { product -> view(product) },
                "nextAfterId" to nextAfterId,
            ),
        )
    }

    private fun respondSearch(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        searchRequests += query
        if (searchStatus != STATUS_OK) {
            server.send(exchange, searchStatus, """{"code":"BROKEN"}""")
            return
        }
        val keyword = query.getValue("q")
        val before = query["before"]?.toLong()
        val size = query["size"]?.toInt() ?: DEFAULT_SEARCH_SIZE
        val found = products.values
            .filter { product -> product.status == "ON_SALE" && product.stock > 0 }
            .filter { product -> product.name.contains(keyword) }
            .filter { product -> query["category"]?.let { category -> product.category == category } ?: true }
            .filter { product -> query["minPrice"]?.let { min -> product.price >= min.toLong() } ?: true }
            .filter { product -> query["maxPrice"]?.let { max -> product.price <= max.toLong() } ?: true }
            .filter { product -> before == null || product.productId < before }
            .sortedByDescending { product -> product.productId }
        val page = found.take(size)
        val nextBefore = if (found.size > size) page.last().productId else null
        sendChecked(
            exchange,
            SEARCH_FIXTURE,
            mapOf(
                "items" to page.map { product -> view(product) },
                "nextBefore" to nextBefore,
            ),
        )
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
        sendChecked(exchange, SALES_FIXTURE, mapOf("items" to summed, "nextCursor" to nextCursor))
    }

    private fun view(product: StubProduct): Map<String, Any> {
        return mapOf(
            "productId" to product.productId,
            "name" to product.name,
            "category" to product.category,
            "price" to product.price,
            "stock" to product.stock,
            "status" to product.status,
            "version" to product.version,
        )
    }

    // 왜: 손으로 쓴 응답이 order의 계약 fixture와 필드가 어긋나면 소비자 시험이 거짓으로 통과하므로 어긋나는 즉시 실패시킴
    private fun sendChecked(exchange: HttpExchange, fixture: String, response: Map<String, Any?>) {
        val shape = SHAPES.getValue(fixture)
        check(response.keys == shape.top) { "스텁 응답 필드 ${response.keys}가 계약 fixture $fixture 의 ${shape.top}와 다름" }
        (response.getValue("items") as List<*>).forEach { item ->
            check((item as Map<*, *>).keys == shape.item) {
                "스텁 항목 필드 ${item.keys}가 계약 fixture $fixture 의 ${shape.item}와 다름"
            }
        }
        server.send(exchange, STATUS_OK, objectMapper.writeValueAsString(response))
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
        const val STATUS_BROKEN = 500
        const val DEFAULT_PRICE = 10_000L
        const val DEFAULT_STOCK = 5
        private const val SCAN_GATE_TIMEOUT_SECONDS = 60L
        private const val DEFAULT_SCAN_SIZE = 1_000
        private const val DEFAULT_SEARCH_SIZE = 20
        private const val DEFAULT_PAGE_ORDERS = 2_000
        private const val LOOKUP_FIXTURE = "order-internal-products/v1/lookup-response.json"
        private const val SCAN_FIXTURE = "order-internal-products/v1/scan-response.json"
        private const val SEARCH_FIXTURE = "order-internal-products/v1/search-response.json"
        private const val SALES_FIXTURE = "order-internal-product-sales/v1/sales-response.json"
        private val SHAPES: Map<String, Shape> = listOf(LOOKUP_FIXTURE, SCAN_FIXTURE, SEARCH_FIXTURE, SALES_FIXTURE)
            .associateWith { fixture ->
                val node = jacksonObjectMapper().readTree(Contracts.fixture(fixture))
                Shape(
                    top = node.propertyNames().toSet(),
                    item = node
                        .get("items")
                        .get(0)
                        .propertyNames()
                        .toSet(),
                )
            }
    }
}
