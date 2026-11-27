package com.daon.commerce.system.support

import com.daon.commerce.catalog.common.domain.ProductStatus
import com.daon.commerce.catalog.ranking.domain.SoldItem
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OrderRankingStub : AutoCloseable {
    data class StubProduct(
        val productId: Long,
        val name: String,
        val price: Long,
        val status: ProductStatus = ProductStatus.ON_SALE,
    )

    data class StubOrder(
        val attemptId: String,
        val approvedAt: Instant,
        val items: List<SoldItem>,
    )

    data class SalesRequest(
        val from: Instant,
        val to: Instant,
        val cursor: String?,
        val pageOrders: Int,
    )

    private val objectMapper = jacksonObjectMapper()
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)

    val products = ConcurrentHashMap<Long, StubProduct>()
    val orders = CopyOnWriteArrayList<StubOrder>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val salesRequests = CopyOnWriteArrayList<SalesRequest>()
    val rejectedTokens = AtomicInteger()
    val url: String

    @Volatile var lookupGate: CountDownLatch? = null

    @Volatile var lookupStatus: Int = STATUS_OK

    @Volatile var salesStatus: Int = STATUS_OK

    @Volatile var onSalesRequest: (Int) -> Unit = {}

    init {
        server.executor = Executors.newFixedThreadPool(HANDLER_THREADS) { task ->
            Thread(task, "order-ranking-stub").apply { isDaemon = true }
        }
        server.createContext("/internal/products") { exchange -> handle(exchange) { respondLookup(exchange) } }
        server.createContext("/internal/product-sales") { exchange -> handle(exchange) { respondSales(exchange) } }
        server.start()
        url = "http://localhost:${server.address.port}"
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

    fun product(
        productId: Long,
        status: ProductStatus = ProductStatus.ON_SALE,
        price: Long = DEFAULT_PRICE,
    ) {
        products[productId] = StubProduct(productId = productId, name = "상품 $productId", price = price, status = status)
    }

    override fun close() {
        server.stop(0)
    }

    private fun handle(
        exchange: HttpExchange,
        respond: () -> Unit,
    ) {
        try {
            val token = exchange.requestHeaders.getFirst("X-Internal-Service-Token")
            if (token != Env.internalServiceToken) {
                rejectedTokens.incrementAndGet()
                send(exchange, STATUS_UNAUTHORIZED, """{"code":"UNAUTHORIZED"}""")
                return
            }
            respond()
        } finally {
            exchange.close()
        }
    }

    private fun respondLookup(exchange: HttpExchange) {
        val ids = queryOf(exchange)["ids"].orEmpty().split(",").filter { text -> text.isNotBlank() }.map { it.toLong() }
        lookupRequests += ids
        lookupGate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (lookupStatus != STATUS_OK) {
            send(exchange, lookupStatus, """{"code":"BROKEN"}""")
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
        send(exchange, STATUS_OK, objectMapper.writeValueAsString(mapOf("items" to items)))
    }

    private fun respondSales(exchange: HttpExchange) {
        val query = queryOf(exchange)
        val request = SalesRequest(
            from = Instant.parse(query.getValue("from")),
            to = Instant.parse(query.getValue("to")),
            cursor = query["cursor"],
            pageOrders = query["pageOrders"]?.toInt() ?: DEFAULT_PAGE_ORDERS,
        )
        salesRequests += request
        onSalesRequest(salesRequests.size)
        if (salesStatus != STATUS_OK) {
            send(exchange, salesStatus, """{"code":"BROKEN"}""")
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
        send(exchange, STATUS_OK, body)
    }

    private fun isAfter(
        order: StubOrder,
        position: Pair<Instant, String>,
    ): Boolean {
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

    private fun queryOf(exchange: HttpExchange): Map<String, String> {
        val raw = exchange.requestURI.rawQuery ?: return emptyMap()
        return raw
            .split("&")
            .filter { pair -> pair.isNotBlank() }
            .associate { pair ->
                URLDecoder.decode(pair.substringBefore('='), Charsets.UTF_8) to
                    URLDecoder.decode(pair.substringAfter('=', ""), Charsets.UTF_8)
            }
    }

    private fun send(
        exchange: HttpExchange,
        status: Int,
        body: String,
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { stream -> stream.write(bytes) }
    }

    companion object {
        const val STATUS_OK = 200
        const val DEFAULT_PRICE = 10_000L
        private const val STATUS_UNAUTHORIZED = 401
        private const val STOCK = 5
        private const val HANDLER_THREADS = 32
        private const val GATE_TIMEOUT_SECONDS = 30L
        private const val DEFAULT_PAGE_ORDERS = 2_000
    }
}
