package com.daon.commerce.system.support

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)

    val products = ConcurrentHashMap<Long, StubProduct>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val searchRequests = CopyOnWriteArrayList<Map<String, String>>()
    val scanRequests = CopyOnWriteArrayList<Long>()
    val rejectedTokens = AtomicInteger()
    val url: String

    @Volatile var lookupStatus: Int = STATUS_OK

    @Volatile var lookupDelayMillis: Long = 0

    @Volatile var searchStatus: Int = STATUS_OK

    @Volatile var scanStatus: Int = STATUS_OK

    @Volatile var scanFailsFromPage: Int = Int.MAX_VALUE

    @Volatile var scanGate: CountDownLatch? = null

    @Volatile var scanReached: CountDownLatch = CountDownLatch(1)

    init {
        server.executor = Executors.newFixedThreadPool(HANDLER_THREADS) { task ->
            Thread(task, "order-product-stub").apply { isDaemon = true }
        }
        server.createContext("/internal/products") { exchange -> handle(exchange) { respondLookup(exchange) } }
        server.createContext("/internal/products/scan") { exchange -> handle(exchange) { respondScan(exchange) } }
        server.createContext("/internal/products/search") { exchange -> handle(exchange) { respondSearch(exchange) } }
        server.start()
        url = "http://localhost:${server.address.port}"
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
        if (lookupDelayMillis > 0) {
            CountDownLatch(1).await(lookupDelayMillis, TimeUnit.MILLISECONDS)
        }
        if (lookupStatus != STATUS_OK) {
            send(exchange, lookupStatus, """{"code":"BROKEN"}""")
            return
        }
        val items = ids.mapNotNull { id -> products[id] }.map { product -> view(product) }
        send(exchange, STATUS_OK, objectMapper.writeValueAsString(mapOf("items" to items)))
    }

    private fun respondScan(exchange: HttpExchange) {
        val query = queryOf(exchange)
        val afterId = query["afterId"]?.toLong() ?: 0
        val size = query["size"]?.toInt() ?: DEFAULT_SCAN_SIZE
        scanRequests += afterId
        scanReached.countDown()
        scanGate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (scanStatus != STATUS_OK || scanRequests.size >= scanFailsFromPage) {
            send(exchange, STATUS_BROKEN, """{"code":"BROKEN"}""")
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
        send(exchange, STATUS_OK, body)
    }

    private fun respondSearch(exchange: HttpExchange) {
        val query = queryOf(exchange)
        searchRequests += query
        if (searchStatus != STATUS_OK) {
            send(exchange, searchStatus, """{"code":"BROKEN"}""")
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
        send(exchange, STATUS_OK, body)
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
        const val STATUS_BROKEN = 500
        const val DEFAULT_PRICE = 10_000L
        const val DEFAULT_STOCK = 5
        private const val STATUS_UNAUTHORIZED = 401
        private const val HANDLER_THREADS = 32
        private const val GATE_TIMEOUT_SECONDS = 60L
        private const val DEFAULT_SCAN_SIZE = 1_000
        private const val DEFAULT_SEARCH_SIZE = 20
    }
}
