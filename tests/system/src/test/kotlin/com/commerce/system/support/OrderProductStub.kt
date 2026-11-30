package com.commerce.system.support

import com.sun.net.httpserver.HttpExchange
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OrderProductStub : AutoCloseable {
    data class StubProduct(
        val productId: Long,
        val name: String,
        val category: String = "uncategorized",
        val price: Long = DEFAULT_PRICE,
        val stock: Int = DEFAULT_STOCK,
        val status: String = "ON_SALE",
        val version: Long = 1,
    )

    private val objectMapper = jacksonObjectMapper()
    private val server = StubHttpServer("order-product-stub")

    val products = ConcurrentHashMap<Long, StubProduct>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val searchRequests = CopyOnWriteArrayList<Map<String, String>>()
    val scanRequests = CopyOnWriteArrayList<Long>()
    val rejectedTokens = server.rejectedTokens
    val url = server.url

    @Volatile var lookupStatus: Int = STATUS_OK

    @Volatile var lookupDelayMillis: Long = 0

    @Volatile var searchStatus: Int = STATUS_OK

    @Volatile var scanStatus: Int = STATUS_OK

    @Volatile var scanFailsFromPage: Int = Int.MAX_VALUE

    @Volatile var scanGate: CountDownLatch? = null

    @Volatile var scanReached: CountDownLatch = CountDownLatch(1)

    init {
        server.route("/internal/v1/products") { exchange -> respondLookup(exchange) }
        server.route("/internal/v1/products/scan") { exchange -> respondScan(exchange) }
        server.route("/internal/v1/products/search") { exchange -> respondSearch(exchange) }
        server.start()
    }

    fun reset() {
        products.clear()
        lookupRequests.clear()
        searchRequests.clear()
        scanRequests.clear()
        rejectedTokens.set(0)
        lookupStatus = STATUS_OK
        lookupDelayMillis = 0
        searchStatus = STATUS_OK
        scanStatus = STATUS_OK
        scanFailsFromPage = Int.MAX_VALUE
        scanGate?.countDown()
        scanGate = null
        scanReached = CountDownLatch(1)
    }

    fun put(product: StubProduct) {
        products[product.productId] = product
    }

    override fun close() {
        server.close()
    }

    private fun respondLookup(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val ids = query["ids"].orEmpty().split(",").filter { text -> text.isNotBlank() }.map { it.toLong() }
        lookupRequests += ids
        if (lookupDelayMillis > 0) {
            CountDownLatch(1).await(lookupDelayMillis, TimeUnit.MILLISECONDS)
        }
        if (lookupStatus != STATUS_OK) {
            server.send(exchange, lookupStatus, """{"code":"BROKEN"}""")
            return
        }
        val items = ids.mapNotNull { id -> products[id] }.map { product -> view(product) }
        server.send(exchange, STATUS_OK, objectMapper.writeValueAsString(mapOf("items" to items)))
    }

    private fun respondScan(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val afterId = query["afterId"]?.toLong() ?: 0
        val size = query["size"]?.toInt() ?: DEFAULT_SCAN_SIZE
        scanRequests += afterId
        scanReached.countDown()
        scanGate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (scanStatus != STATUS_OK || scanRequests.size >= scanFailsFromPage) {
            server.send(exchange, STATUS_BROKEN, """{"code":"BROKEN"}""")
            return
        }
        val found = products.values.filter { product -> product.productId > afterId }.sortedBy { it.productId }
        val page = found.take(size)
        val nextAfterId = if (found.size > size) page.last().productId else null
        val body = objectMapper.writeValueAsString(
            mapOf(
                "items" to page.map {
                    view(it)
                },
                "nextAfterId" to nextAfterId,
            ),
        )
        server.send(exchange, STATUS_OK, body)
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
        val body = objectMapper.writeValueAsString(mapOf("items" to page.map { view(it) }, "nextBefore" to nextBefore))
        server.send(exchange, STATUS_OK, body)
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

    companion object {
        const val STATUS_OK = 200
        const val STATUS_BROKEN = 500
        const val DEFAULT_PRICE = 10_000L
        const val DEFAULT_STOCK = 5
        private const val GATE_TIMEOUT_SECONDS = 60L
        private const val DEFAULT_SCAN_SIZE = 1_000
        private const val DEFAULT_SEARCH_SIZE = 20
    }
}
