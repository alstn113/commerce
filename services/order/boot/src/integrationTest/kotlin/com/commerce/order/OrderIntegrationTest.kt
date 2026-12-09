package com.commerce.order

import com.commerce.order.cancel.application.CancelHeldOrdersService
import com.commerce.order.cancel.application.CancelOrderService
import com.commerce.order.cart.application.AddCartItemService
import com.commerce.order.cart.application.ChangeCartItemQuantityService
import com.commerce.order.cart.application.GetCartService
import com.commerce.order.cart.application.RemoveCartItemService
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.cart.application.dto.CartQuery
import com.commerce.order.checkout.application.CheckoutOrderHandler
import com.commerce.order.checkout.application.CreateCheckoutService
import com.commerce.order.checkout.application.PlaceCheckoutOrderService
import com.commerce.order.checkout.application.dto.CreateCheckoutCommand
import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderCommand
import com.commerce.order.ordering.application.ExpireUnpaidOrdersService
import com.commerce.order.ordering.application.GetOrderService
import com.commerce.order.ordering.application.ListOrdersService
import com.commerce.order.ordering.application.dto.ListOrdersQuery
import com.commerce.order.ordering.application.dto.OrderItemUnitResult
import com.commerce.order.ordering.application.dto.OrderListItemResult
import com.commerce.order.ordering.application.dto.OrderPageResult
import com.commerce.order.ordering.application.dto.OrderQuery
import com.commerce.order.ordering.application.dto.OrderResult
import com.commerce.order.ordering.application.dto.PaymentAttemptResult
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.order.outbox.application.RelayOrderEventsService
import com.commerce.order.payment.application.ConfirmPaymentService
import com.commerce.order.payment.application.PreparePaymentService
import com.commerce.order.payment.application.RelayCouponCommandsService
import com.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.commerce.order.payment.application.dto.PayOutcome
import com.commerce.order.payment.application.dto.PayResult
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.order.payment.presentation.consumer.CouponReplyListener
import com.commerce.order.product.application.AddSkuService
import com.commerce.order.product.application.ChangeProductService
import com.commerce.order.product.application.ChangeSkuService
import com.commerce.order.product.application.CreateProductService
import com.commerce.order.product.application.DeleteProductService
import com.commerce.order.product.application.DeleteSkuService
import com.commerce.order.product.application.RelayProductEventsService
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.CreateProductCommand
import com.commerce.order.product.application.dto.CreatedProductResult
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.application.dto.ProductAdminResult
import com.commerce.order.reconciliation.application.ReconcilePaymentsService
import com.commerce.support.ApiContract
import com.commerce.support.Containers
import com.commerce.support.DataCleaner
import com.commerce.support.Http
import com.commerce.support.InternalService
import com.commerce.support.JwksStub
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.sql.DriverManager
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@SpringBootTest(
    classes = [OrderApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "commerce.jobs-enabled=false",
        "${SqlInterceptor.PROPERTY}=com.commerce.order.SqlInterceptor",
    ],
)
@Import(TestBeans::class)
@ActiveProfiles("test")
abstract class OrderIntegrationTest {
    @Autowired lateinit var orderDatabase: JdbcClient

    @Autowired lateinit var environment: Environment

    @Autowired lateinit var createProductService: CreateProductService

    @Autowired lateinit var changeProductService: ChangeProductService

    @Autowired lateinit var deleteProductService: DeleteProductService

    @Autowired lateinit var addSkuService: AddSkuService

    @Autowired lateinit var changeSkuService: ChangeSkuService

    @Autowired lateinit var deleteSkuService: DeleteSkuService

    @Autowired lateinit var addCartItemService: AddCartItemService

    @Autowired lateinit var changeCartItemQuantityService: ChangeCartItemQuantityService

    @Autowired lateinit var removeCartItemService: RemoveCartItemService

    @Autowired lateinit var getCartService: GetCartService

    @Autowired lateinit var createCheckoutService: CreateCheckoutService

    @Autowired lateinit var placeCheckoutOrderService: PlaceCheckoutOrderService

    @Autowired lateinit var checkoutOrderHandler: CheckoutOrderHandler

    @Autowired lateinit var transactionTemplate: TransactionTemplate

    @Autowired lateinit var getOrderService: GetOrderService

    @Autowired lateinit var listOrdersService: ListOrdersService

    @Autowired lateinit var expireUnpaidOrdersService: ExpireUnpaidOrdersService

    @Autowired lateinit var preparePaymentService: PreparePaymentService

    @Autowired lateinit var confirmPaymentService: ConfirmPaymentService

    @Autowired lateinit var reconcilePaymentsService: ReconcilePaymentsService

    @Autowired lateinit var cancelHeldOrdersService: CancelHeldOrdersService

    @Autowired lateinit var cancelOrderService: CancelOrderService

    @Autowired lateinit var relayCouponCommandsService: RelayCouponCommandsService

    @Autowired lateinit var relayOrderEventsService: RelayOrderEventsService

    @Autowired lateinit var relayProductEventsService: RelayProductEventsService

    @Autowired lateinit var faultyCouponClient: FaultyCouponClient

    @Autowired lateinit var faultyCouponCommandPublisher: FaultyCouponCommandPublisher

    @Autowired lateinit var kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry

    @Autowired lateinit var fakeTossPayments: FaultyTossPayments

    @Autowired lateinit var faultyEventPublisher: FaultyEventPublisher

    @Autowired lateinit var faultyProductEventPublisher: FaultyProductEventPublisher

    @Autowired lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    @Autowired lateinit var bulkheadRegistry: BulkheadRegistry

    val orderApi by lazy {
        Http(contract = ApiContract.of("order")) { "http://localhost:${environment.getProperty("local.server.port")}" }
    }

    @BeforeEach
    fun clean() {
        KafkaSupport.awaitAssignedPartitions(kafkaListenerEndpointRegistry, COUPON_RESULT_PARTITIONS)
        DataCleaner.clean(orderDatabase)
        orderDatabase
            .sql("ALTER TABLE orders AUTO_INCREMENT = ${orderIdBase.addAndGet(ORDER_ID_RANGE)}")
            .update()
        orderDatabase.sql("ALTER TABLE skus AUTO_INCREMENT = $SKU_ID_BASE").update()
        CouponSimulator.start()
        CouponSimulator.reset()
        TestClock.reset()
        SqlInterceptor.clear()
        faultyCouponClient.reset()
        faultyCouponCommandPublisher.reset()
        fakeTossPayments.reset()
        faultyEventPublisher.reset()
        faultyProductEventPublisher.reset()
        circuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    fun template(
        name: String = "쿠폰",
        type: String = "FIXED",
        value: Long = 3_000,
        min: Long = 10_000,
        validDays: Int = 30,
        maxDiscount: Long? = null,
    ): Long {
        return CouponSimulator.template(
            name = name,
            type = type,
            value = value,
            minOrderAmount = min,
            maxDiscount = maxDiscount,
            validDays = validDays,
        )
    }

    fun issued(templateId: Long, userId: Long): Long {
        return CouponSimulator.issue(templateId = templateId, userId = userId)
    }

    fun couponStatus(userCouponId: Long): String {
        return CouponSimulator.couponStatus(userCouponId)
    }

    fun usageStatus(usageId: String): String? {
        return CouponSimulator.usageStatus(usageId)
    }

    fun <T> whileCouponStopped(block: () -> T): T {
        return CouponSimulator.whileStopped(block)
    }

    fun product(
        price: Long,
        availableQuantity: Int = 100,
        name: String = "p$price",
        category: String = "uncategorized",
    ): Long {
        return createProductService(
            CreateProductCommand(
                name = name,
                category = category,
                skus = listOf(NewSku(price = price, availableQuantity = availableQuantity)),
            ),
        ).productId
    }

    fun productWithSkus(
        skus: List<NewSku>,
        optionNames: List<String> = listOf("색상", "사이즈"),
        name: String = "옵션 상품",
    ): CreatedProductResult {
        return createProductService(
            CreateProductCommand(
                name = name,
                skus = skus,
                optionNames = optionNames,
            ),
        )
    }

    fun changePrice(productId: Long, price: Long, expectedVersion: Long? = null): ProductAdminResult {
        return changeSkuService(
            ChangeSkuCommand(
                productId = productId,
                skuId = skuOf(productId),
                expectedVersion = expectedVersion,
                price = price,
            ),
        )
    }

    fun skuOf(productId: Long): Long {
        return orderDatabase
            .sql("SELECT MIN(id) FROM skus WHERE product_id = ?")
            .param(productId)
            .query(Long::class.java)
            .single()
    }

    fun orderOf(userId: Long, vararg lines: Pair<Long, Int>): Long {
        lines.forEach { (productId, quantity) ->
            addCartItemService(
                AddCartItemCommand(
                    userId = userId,
                    skuId = skuOf(productId),
                    quantity = quantity,
                ),
            )
        }
        return placeWholeCart(userId)
    }

    fun placeWholeCart(userId: Long): Long {
        val skuIds = getCartService(CartQuery(userId = userId)).map { line -> line.skuId }.toSet()
        return placeOrder(userId = userId, skuIds = skuIds)
    }

    fun placeOrder(userId: Long, skuIds: Set<Long>): Long {
        val checkout = createCheckoutService(CreateCheckoutCommand(userId = userId, skuIds = skuIds))
        return orderCheckout(
            userId = userId,
            checkoutId = checkout.checkoutId,
            expectedAmount = checkout.payAmount,
        )
    }

    fun orderCheckout(userId: Long, checkoutId: Long, expectedAmount: Long): Long {
        val placed = transactionTemplate.execute {
            checkoutOrderHandler.place(
                PlaceCheckoutOrderCommand(
                    userId = userId,
                    checkoutId = checkoutId,
                    expectedAmount = expectedAmount,
                ),
            )
        }
        return checkNotNull(placed).orderId
    }

    fun orderPage(
        userId: Long,
        before: Long? = null,
        size: Int = 20,
        status: OrderStatus? = null,
    ): OrderPageResult {
        return listOrdersService(
            ListOrdersQuery(
                userId = userId,
                before = before,
                size = size,
                status = status,
            ),
        )
    }

    fun listedOrder(orderId: Long, userId: Long = 1): OrderListItemResult {
        return orderPage(
            userId = userId,
            size = ListOrdersQuery.MAX_SIZE,
        ).items.single { item -> item.orderId == orderId }
    }

    fun orderResultOf(orderId: Long): OrderResult {
        val ownerId = orderDatabase
            .sql("SELECT user_id FROM orders WHERE id = ?")
            .param(orderId)
            .query(Long::class.java)
            .single()
        return getOrderService(
            OrderQuery(
                orderId = orderId,
                userId = ownerId,
            ),
        )
    }

    fun orderStatus(orderId: Long): String {
        return orderResultOf(orderId).status
    }

    fun attempts(orderId: Long): List<PaymentAttemptResult> {
        return orderResultOf(orderId).attempts
    }

    fun widget(payResult: PayResult): String {
        return fakeTossPayments.authenticate(
            orderId = payResult.attemptId!!,
            amount = payResult.amount!!,
        )
    }

    fun pay(orderId: Long, userId: Long, userCouponId: Long? = null): PayResult {
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = userId,
                userCouponId = userCouponId,
            ),
        )
        if (prepared.outcome != PayOutcome.READY) {
            return prepared
        }
        return confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = userId,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = prepared.amount!!,
            ),
        )
    }

    fun paymentKey(attemptId: String): String {
        return orderDatabase
            .sql("SELECT payment_key FROM payment_attempts WHERE id = ?")
            .param(attemptId)
            .query(String::class.java)
            .single()
    }

    fun relayAll() {
        repeat(RELAY_ROUNDS) {
            val relayed = relayCouponCommandsService()
            eventually(COUPON_RESULT_TIMEOUT_MILLIS) {
                withClue({ "결과가 반영되지 않은 SENDING 행이 남음: ${outboxRows()}" }) {
                    outboxCount("SENDING") shouldBe 0
                }
            }
            if (relayed == 0) {
                return
            }
        }
        error("쿠폰 명령 outbox를 ${RELAY_ROUNDS}바퀴 안에 비우지 못함")
    }

    fun insertOutboxRow(
        orderId: Long,
        command: String,
        usageId: String,
        status: String,
    ): Long {
        val payload = when (command) {
            "confirm" -> """{"discountAmount":1,"seq":2}"""
            "release" -> """{"reason":"PAYMENT_FAILED","seq":3}"""
            else -> """{"cancelCompletedAt":"2026-11-26T03:00:00Z","fault":"CUSTOMER","seq":3}"""
        }
        val now = TestClock.instant().plusSeconds(FAR_FUTURE_SECONDS)
        orderDatabase
            .sql(
                """
                INSERT INTO coupon_usage_commands(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).params(orderId, command, usageId, payload, status, now.toTimestamp(), now.toTimestamp())
            .update()
        return orderDatabase.sql("SELECT MAX(id) FROM coupon_usage_commands").query(Long::class.java).single()
    }

    fun usageResult(
        commandId: Long,
        orderId: Long,
        usageId: String,
        type: String,
        kind: String,
        outcome: String,
        extra: Map<String, Any?> = emptyMap(),
    ): String {
        return jacksonObjectMapper().writeValueAsString(
            mapOf(
                "schemaVersion" to 1,
                "commandId" to commandId,
                "orderId" to orderId,
                "usageId" to usageId,
                "type" to type,
                "kind" to kind,
                "outcome" to outcome,
            ) +
                extra,
        )
    }

    fun sendUsageResult(orderId: Long, body: String) {
        KafkaSupport.send(
            topic = CouponReplyListener.USAGE_RESULTS_TOPIC,
            key = orderId.toString(),
            value = body,
        )
    }

    fun awaitResultsProcessed(orderId: Long) {
        val usageId = "sentinel_${UUID.randomUUID()}"
        val id = insertOutboxRow(
            orderId = orderId,
            command = "confirm",
            usageId = usageId,
            status = "SENDING",
        )
        sendUsageResult(
            orderId = orderId,
            body = usageResult(
                commandId = id,
                orderId = orderId,
                usageId = usageId,
                type = "CONFIRM",
                kind = "DONE",
                outcome = "CONFIRMED",
            ),
        )
        eventually(COUPON_RESULT_TIMEOUT_MILLIS) {
            outboxStatus(id) shouldBe "DONE"
        }
    }

    fun <T> whileResultsStopped(block: () -> T): T {
        val containers = kafkaListenerEndpointRegistry
            .listenerContainers
            .filter { container -> container.groupId == CouponReplyListener.USAGE_RESULTS_GROUP }
        containers.forEach { container -> container.stop() }
        try {
            return block()
        } finally {
            containers.forEach { container -> container.start() }
            KafkaSupport.awaitAssignedPartitions(kafkaListenerEndpointRegistry, COUPON_RESULT_PARTITIONS)
        }
    }

    fun outboxStatus(id: Long): String {
        return orderDatabase
            .sql("SELECT status FROM coupon_usage_commands WHERE id = ?")
            .param(id)
            .query(String::class.java)
            .single()
    }

    fun outboxCount(status: String): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM coupon_usage_commands WHERE status = ?")
            .param(status)
            .query(Int::class.java)
            .single()
    }

    fun outboxRows(): List<Triple<String, String, Int>> {
        return orderDatabase
            .sql("SELECT command, status, attempts FROM coupon_usage_commands ORDER BY id")
            .query { resultSet, _ -> Triple(resultSet.getString(1), resultSet.getString(2), resultSet.getInt(3)) }
            .list()
    }

    fun <T> lockTable(table: String, block: () -> T): T {
        DriverManager
            .getConnection(
                Containers.mysql.jdbcUrl,
                Containers.mysql.username,
                Containers.mysql.password,
            ).use { connection ->
                connection.createStatement().use { statement -> statement.execute("LOCK TABLES $table WRITE") }
                try {
                    return block()
                } finally {
                    connection.createStatement().use { statement -> statement.execute("UNLOCK TABLES") }
                }
            }
    }

    fun blockedStatements(): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM information_schema.processlist WHERE state = 'Waiting for table metadata lock'")
            .query(Int::class.java)
            .single()
    }

    fun lockWaiters(table: String): Int {
        return orderDatabase
            .sql(
                """
                SELECT COUNT(*)
                FROM performance_schema.data_lock_waits waits
                JOIN performance_schema.data_locks locks ON locks.ENGINE_LOCK_ID = waits.BLOCKING_ENGINE_LOCK_ID
                WHERE locks.OBJECT_NAME = ?
                """.trimIndent(),
            ).param(table)
            .query(Int::class.java)
            .single()
    }

    fun availableQuantity(productId: Long): Int {
        return orderDatabase
            .sql("SELECT COALESCE(SUM(available_quantity), 0) FROM skus WHERE product_id = ?")
            .param(productId)
            .query(Int::class.java)
            .single()
    }

    fun skuStock(skuId: Long): Int {
        return orderDatabase
            .sql("SELECT available_quantity FROM skus WHERE id = ?")
            .param(skuId)
            .query(Int::class.java)
            .single()
    }

    fun productVersion(productId: Long): Long {
        return orderDatabase
            .sql("SELECT version FROM products WHERE id = ?")
            .param(productId)
            .query(Long::class.java)
            .single()
    }

    fun productEvents(productId: Long): List<JsonNode> {
        return orderDatabase
            .sql("SELECT payload FROM product_outbox_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query(String::class.java)
            .list()
            .map { payload -> jacksonObjectMapper().readTree(payload) }
    }

    fun units(orderId: Long): List<OrderItemUnitResult> {
        return orderResultOf(orderId).units
    }

    fun paidOrder(userCouponId: Long?, vararg lines: Pair<Long, Int>): Pair<Long, String> {
        val orderId = orderOf(1, *lines)
        val payResult = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        check(payResult.code == "PAID") { payResult }
        relayAll()
        return orderId to "${payResult.attemptId}_$userCouponId"
    }

    fun approvedAt(orderId: Long): Instant {
        return orderDatabase
            .sql("SELECT approved_at FROM payment_attempts WHERE order_id = ? AND approved_at IS NOT NULL")
            .param(orderId)
            .query { resultSet, _ -> resultSet.getTimestamp(1).toInstant() }
            .single()
    }

    fun orderEventData(orderId: Long, type: String): List<JsonNode> {
        return orderDatabase
            .sql("SELECT payload FROM order_outbox_events WHERE order_id = ? AND type = ? ORDER BY id")
            .params(orderId, type)
            .query(String::class.java)
            .list()
            .map { payload -> jacksonObjectMapper().readTree(payload).get("data") }
    }

    fun eventItems(data: JsonNode): List<Pair<Long, Int>> {
        return data.get("items").values().map { item -> item.get("productId").asLong() to item.get("quantity").asInt() }
    }

    companion object {
        private const val ORDER_ID_RANGE = 1_000_000L
        private const val SKU_ID_BASE = 5_000_000L
        private const val RELAY_ROUNDS = 50
        private const val FAR_FUTURE_SECONDS = 86_400L
        private const val ORDER_EVENTS_TOPIC = "order-events"
        private const val ORDER_EVENT_PARTITIONS = 3
        private const val COUPON_RESULT_PARTITIONS = 3
        private const val COUPON_RESULT_TIMEOUT_MILLIS = 30_000L

        // 앞 시험이 남긴 늦은 Kafka 소비가 다음 시험의 주문과 섞이지 않게 시험마다 주문 ID 범위를 나눔
        val orderIdBase = AtomicLong()

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            // 쿠폰·알림 서비스가 없어 이 토픽들을 아무도 만들어 주지 않음
            KafkaSupport.createTopic(ORDER_EVENTS_TOPIC, ORDER_EVENT_PARTITIONS)
            KafkaSupport.createTopic(CouponReplyListener.USAGE_RESULTS_TOPIC, COUPON_RESULT_PARTITIONS)
            registry.add("spring.datasource.url") { Containers.mysql.jdbcUrl }
            registry.add("spring.datasource.username") { Containers.mysql.username }
            registry.add("spring.datasource.password") { Containers.mysql.password }
            registry.add("commerce.coupon-base-url") { CouponSimulator.url }
            registry.add("spring.kafka.bootstrap-servers") { Containers.kafka.bootstrapServers }
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { JwksStub.jwkSetUri }
            registry.add("commerce.internal-service-token") { InternalService.TOKEN }
        }
    }
}
