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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class OrderDisplayStub : AutoCloseable {
    data class StubProduct(
        val productId: Long,
        val name: String,
        val price: Long,
        val status: String = ON_SALE,
        val purchasable: Boolean = true,
    )

    private val objectMapper = jacksonObjectMapper()
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)

    val products = ConcurrentHashMap<Long, StubProduct>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val rejectedTokens = AtomicInteger()
    val url: String

    @Volatile var gate: CountDownLatch? = null

    @Volatile var holdFirstLookup: CountDownLatch? = null

    private val firstLookupHeld = AtomicBoolean(false)

    @Volatile var status: Int = STATUS_OK

    @Volatile var errorCode: String = "BROKEN"

    @Volatile var delayMillis: Long = 0

    init {
        server.executor = Executors.newFixedThreadPool(HANDLER_THREADS) { task ->
            Thread(task, "order-display-stub").apply { isDaemon = true }
        }
        server.createContext("/internal/display/products") { exchange -> handle(exchange) }
        server.start()
        url = "http://localhost:${server.address.port}"
    }

    fun reset() {
        products.clear()
        lookupRequests.clear()
        rejectedTokens.set(0)
        gate?.countDown()
        gate = null
        holdFirstLookup?.countDown()
        holdFirstLookup = null
        firstLookupHeld.set(false)
        status = STATUS_OK
        errorCode = "BROKEN"
        delayMillis = 0
    }

    fun product(
        productId: Long,
        status: String = ON_SALE,
        price: Long = DEFAULT_PRICE,
        purchasable: Boolean = true,
    ) {
        products[productId] = StubProduct(
            productId = productId,
            name = "상품 $productId",
            price = price,
            status = status,
            purchasable = purchasable,
        )
    }

    override fun close() {
        server.stop(0)
    }

    private fun handle(exchange: HttpExchange) {
        try {
            val token = exchange.requestHeaders.getFirst("X-Internal-Service-Token")
            if (token != Env.internalServiceToken) {
                rejectedTokens.incrementAndGet()
                send(exchange, STATUS_UNAUTHORIZED, """{"code":"UNAUTHORIZED"}""")
                return
            }
            respond(exchange)
        } finally {
            exchange.close()
        }
    }

    private fun respond(exchange: HttpExchange) {
        val ids = queryOf(exchange)["ids"].orEmpty().split(",").filter { text -> text.isNotBlank() }.map { it.toLong() }
        lookupRequests += ids
        gate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (holdFirstLookup != null && firstLookupHeld.compareAndSet(false, true)) {
            holdFirstLookup?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        if (delayMillis > 0) {
            CountDownLatch(1).await(delayMillis, TimeUnit.MILLISECONDS)
        }
        if (status != STATUS_OK) {
            send(exchange, status, """{"code":"$errorCode"}""")
            return
        }
        val items = ids.mapNotNull { id -> products[id] }.map { product ->
            mapOf(
                "productId" to product.productId,
                "name" to product.name,
                "price" to product.price,
                "status" to product.status,
                "purchasable" to product.purchasable,
                "version" to 1,
            )
        }
        send(exchange, STATUS_OK, objectMapper.writeValueAsString(mapOf("items" to items)))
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

    private fun send(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { stream -> stream.write(bytes) }
    }

    companion object {
        const val STATUS_OK = 200
        const val ON_SALE = "ON_SALE"
        const val DEFAULT_PRICE = 10_000L
        private const val STATUS_UNAUTHORIZED = 401
        private const val HANDLER_THREADS = 32
        private const val GATE_TIMEOUT_SECONDS = 30L
    }
}
