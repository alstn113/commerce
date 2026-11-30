package com.commerce.display

import com.commerce.support.Contracts
import com.commerce.support.StubHttpServer
import com.sun.net.httpserver.HttpExchange
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class OrderDisplayStub : AutoCloseable {
    data class StubProduct(
        val productId: Long,
        val name: String,
        val price: Long,
        val status: String = ON_SALE,
        val purchasable: Boolean = true,
    )

    private val objectMapper = jacksonObjectMapper()
    private val server = StubHttpServer("order-display-stub")

    val products = ConcurrentHashMap<Long, StubProduct>()
    val lookupRequests = CopyOnWriteArrayList<List<Long>>()
    val rejectedTokens = server.rejectedTokens
    val url = server.url

    @Volatile var gate: CountDownLatch? = null

    @Volatile var holdFirstLookup: CountDownLatch? = null

    private val firstLookupHeld = AtomicBoolean(false)

    @Volatile var status: Int = STATUS_OK

    @Volatile var errorCode: String = "BROKEN"

    @Volatile var delayMillis: Long = 0

    init {
        server.route("/internal/v1/display/products") { exchange -> respond(exchange) }
        server.start()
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
        server.close()
    }

    private fun respond(exchange: HttpExchange) {
        val query = server.queryOf(exchange)
        val ids = query["ids"]
            .orEmpty()
            .split(",")
            .filter { text -> text.isNotBlank() }
            .map { it.toLong() }
        lookupRequests += ids
        gate?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (holdFirstLookup != null && firstLookupHeld.compareAndSet(false, true)) {
            holdFirstLookup?.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        if (delayMillis > 0) {
            CountDownLatch(1).await(delayMillis, TimeUnit.MILLISECONDS)
        }
        if (status != STATUS_OK) {
            server.send(exchange, status, """{"code":"$errorCode"}""")
            return
        }
        val items = ids.mapNotNull { id -> products[id] }.map { product -> itemOf(product) }
        server.send(exchange, STATUS_OK, objectMapper.writeValueAsString(mapOf("items" to items)))
    }

    // 왜: 손으로 쓴 응답이 order의 계약 fixture와 필드가 어긋나면 소비자 시험이 거짓으로 통과하므로 어긋나는 즉시 실패시킴
    private fun itemOf(product: StubProduct): Map<String, Any> {
        val item = mapOf(
            "productId" to product.productId,
            "name" to product.name,
            "price" to product.price,
            "status" to product.status,
            "purchasable" to product.purchasable,
            "version" to 1,
        )
        check(item.keys == FIXTURE_KEYS) { "스텁 필드 ${item.keys}가 계약 fixture ${FIXTURE_KEYS}와 다름" }
        return item
    }

    companion object {
        const val STATUS_OK = 200
        const val ON_SALE = "ON_SALE"
        const val DEFAULT_PRICE = 10_000L
        private const val GATE_TIMEOUT_SECONDS = 30L
        private val FIXTURE_KEYS: Set<String> = jacksonObjectMapper()
            .readTree(Contracts.fixture("order-internal-display-products/v1/lookup-response.json"))
            .get("items")
            .get(0)
            .propertyNames()
            .toSet()
    }
}
