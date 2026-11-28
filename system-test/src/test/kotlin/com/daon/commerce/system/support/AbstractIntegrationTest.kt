package com.daon.commerce.system.support

import com.daon.commerce.notification.application.DispatchNotificationsService
import com.daon.commerce.notification.infra.sender.FakeMessageVendorClient
import com.daon.commerce.order.OrderApplication
import com.daon.commerce.order.cancel.application.CancelHeldOrdersService
import com.daon.commerce.order.cancel.application.CancelOrderService
import com.daon.commerce.order.cart.application.AddCartItemService
import com.daon.commerce.order.cart.application.ChangeCartItemQuantityService
import com.daon.commerce.order.cart.application.GetCartService
import com.daon.commerce.order.cart.application.RemoveCartItemService
import com.daon.commerce.order.cart.application.dto.AddCartItemCommand
import com.daon.commerce.order.config.UsageKafkaConfig
import com.daon.commerce.order.ordering.application.ExpireUnpaidOrdersService
import com.daon.commerce.order.ordering.application.GetOrderService
import com.daon.commerce.order.ordering.application.ListOrdersService
import com.daon.commerce.order.ordering.application.PlaceOrderService
import com.daon.commerce.order.ordering.application.dto.ListOrdersQuery
import com.daon.commerce.order.ordering.application.dto.OrderListItemResult
import com.daon.commerce.order.ordering.application.dto.OrderPageResult
import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.ordering.application.dto.OrderUnitResult
import com.daon.commerce.order.ordering.application.dto.PaymentAttemptResult
import com.daon.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.daon.commerce.order.ordering.domain.OrderStatus
import com.daon.commerce.order.outbox.application.RelayOrderEventsService
import com.daon.commerce.order.outbox.infra.coupon.RestCouponClient
import com.daon.commerce.order.payment.application.ConfirmPaymentService
import com.daon.commerce.order.payment.application.PreparePaymentService
import com.daon.commerce.order.payment.application.RelayCouponCommandsService
import com.daon.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.daon.commerce.order.payment.application.dto.PayOutcome
import com.daon.commerce.order.payment.application.dto.PayResult
import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.order.product.application.AddSkuService
import com.daon.commerce.order.product.application.ChangeProductService
import com.daon.commerce.order.product.application.ChangeSkuService
import com.daon.commerce.order.product.application.CreateProductService
import com.daon.commerce.order.product.application.DeleteProductService
import com.daon.commerce.order.product.application.DeleteSkuService
import com.daon.commerce.order.product.application.RelayProductEventsService
import com.daon.commerce.order.product.application.dto.ChangeSkuCommand
import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.dto.CreatedProductResult
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.application.dto.ProductAdminResult
import com.daon.commerce.order.reconciliation.application.ReconcilePaymentsService
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.OffsetSpec
import org.apache.kafka.clients.consumer.OffsetAndMetadata
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@SpringBootTest(
    classes = [OrderApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.config.name=order",
        "commerce.jobs-enabled=false",
        "${SqlInterceptor.PROPERTY}=com.daon.commerce.system.support.SqlInterceptor",
    ],
)
@Import(TestBeans::class)
@ActiveProfiles(Env.TEST_PROFILE)
abstract class AbstractIntegrationTest {
    @Autowired lateinit var orderDatabase: JdbcClient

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

    @Autowired lateinit var placeOrderService: PlaceOrderService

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

    val notificationCircuitBreakerRegistry: CircuitBreakerRegistry
        get() {
            return Env.notificationApp.getBean(CircuitBreakerRegistry::class.java)
        }

    val fakeMessageVendorClient: FakeMessageVendorClient
        get() {
            return Env.notificationApp.getBean(FakeMessageVendorClient::class.java)
        }

    val faultyUsageResultPublisher: FaultyUsageResultPublisher
        get() {
            return Env.couponApp.getBean(FaultyUsageResultPublisher::class.java)
        }

    val dispatchNotificationsService: DispatchNotificationsService
        get() {
            return Env.notificationApp.getBean(DispatchNotificationsService::class.java)
        }

    val coupon: Http by lazy {
        Http(headers = mapOf(RestCouponClient.INTERNAL_SERVICE_TOKEN_HEADER to Env.internalServiceToken)) {
            Env.couponUrl
        }
    }

    val couponApi by lazy { Http { Env.couponUrl } }

    companion object {
        private const val ORDER_ID_RANGE = 1_000_000L
        private const val SKU_ID_BASE = 5_000_000L
        private const val RELAY_ROUNDS = 50
        private const val COUPON_RESULT_PARTITIONS = 3
        private const val FAR_FUTURE_SECONDS = 86_400L
        private const val COUPON_USAGE_GROUP = "coupon-usage"
        private const val COUPON_ASSIGNED_PARTITIONS = 6
        private const val COUPON_RESULT_TIMEOUT_MILLIS = 30_000L
        private const val CONCURRENT_TIMEOUT_SECONDS = 30L
        private const val POLL_INTERVAL_MILLIS = 100L

        val orderIdBase = AtomicLong()

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { Env.url("order_db") }
            registry.add("spring.datasource.username") { "root" }
            registry.add("spring.datasource.password") { "root" }
            registry.add("commerce.coupon-base-url") { Env.couponUrl }
            registry.add("spring.kafka.bootstrap-servers") { Env.kafka.bootstrapServers }
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { Env.jwkSetUri }
        }
    }

    @BeforeEach
    fun clean() {
        Env.awaitAssignedPartitions(kafkaListenerEndpointRegistry, COUPON_RESULT_PARTITIONS)
        DataCleaner.clean(orderDatabase)
        orderDatabase
            .sql("ALTER TABLE orders AUTO_INCREMENT = ${orderIdBase.addAndGet(ORDER_ID_RANGE)}")
            .update()
        orderDatabase.sql("ALTER TABLE skus AUTO_INCREMENT = $SKU_ID_BASE").update()
        DataCleaner.clean(Env.notificationDatabase)
        DataCleaner.clean(Env.couponDatabase)
        DataCleaner.clean(Env.userDatabase)
        Env.redis.execInContainer("redis-cli", "FLUSHALL")
        TestClock.reset()
        SqlInterceptor.clear()
        faultyCouponClient.reset()
        faultyCouponCommandPublisher.reset()
        faultyUsageResultPublisher.reset()
        fakeTossPayments.reset()
        faultyEventPublisher.failNext.set(0)
        faultyEventPublisher.neverAcknowledgeNext.set(0)
        faultyProductEventPublisher.failNext.set(0)
        faultyProductEventPublisher.neverAcknowledgeNext.set(0)
        fakeMessageVendorClient.reset()
        circuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
        notificationCircuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    fun product(
        price: Long,
        stock: Int = 100,
        name: String = "p$price",
        category: String = "uncategorized",
    ): Long {
        return createProductService(
            CreateProductCommand(
                name = name,
                category = category,
                skus = listOf(NewSku(price = price, stock = stock)),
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
        return placeOrderService(PlaceOrderCommand(userId = userId))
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

    fun template(
        type: String = "FIXED",
        value: Long = 3000,
        min: Long = 10_000,
        maxIssue: Int = 100,
        validDays: Int = 30,
        maxDiscount: Long? = null,
        firstCome: Boolean = false,
        waitingRoom: Boolean = false,
    ): Long {
        val response = couponApi.asAdmin().post(
            path = "/coupon-templates",
            body = mapOf(
                "name" to "t",
                "discountType" to type,
                "discountValue" to value,
                "maxDiscount" to maxDiscount,
                "minOrderAmount" to min,
                "maxIssueCount" to maxIssue,
                "validDays" to validDays,
                "firstCome" to firstCome,
                "waitingRoom" to waitingRoom,
            ),
        )
        return (response.map["templateId"] as Number).toLong()
    }

    fun issue(templateId: Long, userId: Long): HttpResult {
        return couponApi.asUser(userId).post("/coupon-templates/$templateId/issue")
    }

    fun issued(templateId: Long, userId: Long): Long {
        return (issue(templateId = templateId, userId = userId).map["userCouponId"] as Number).toLong()
    }

    fun couponStatus(userCouponId: Long): String {
        val (status, expiresAt) = Env.couponDatabase
            .sql("SELECT status, expires_at FROM user_coupons WHERE id = ?")
            .param(userCouponId)
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getTimestamp(2).toInstant() }
            .single()
        if (status == "ISSUED" && !expiresAt.isAfter(TestClock.instant())) {
            return "EXPIRED"
        }
        return status
    }

    fun usageStatus(usageId: String): String? {
        return Env.couponDatabase
            .sql("SELECT status FROM coupon_usages WHERE usage_id = ?")
            .param(usageId)
            .query(String::class.java)
            .optional()
            .orElse(null)
    }

    fun orderStatus(orderId: Long): String {
        return getOrderService(OrderQuery(orderId = orderId)).status
    }

    fun attempts(orderId: Long): List<PaymentAttemptResult> {
        return getOrderService(OrderQuery(orderId = orderId)).attempts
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
                INSERT INTO coupon_commands(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
            ).params(orderId, command, usageId, payload, status, now.toTimestamp(), now.toTimestamp())
            .update()
        return orderDatabase.sql("SELECT MAX(id) FROM coupon_commands").query(Long::class.java).single()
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
                "commandId" to commandId,
                "orderId" to orderId,
                "usageId" to usageId,
                "type" to type,
                "kind" to kind,
                "outcome" to outcome,
            ) + extra,
        )
    }

    fun sendUsageResult(orderId: Long, body: String, signature: String? = usageResultSignature(orderId, body)) {
        val record = ProducerRecord(UsageKafkaConfig.USAGE_RESULTS_TOPIC, orderId.toString(), body)
        if (signature != null) {
            record.headers().add(MessageSignature.HEADER, signature.toByteArray(Charsets.UTF_8))
        }
        rawProducer().use { producer -> producer.send(record).get() }
    }

    fun usageResultSignature(orderId: Long, body: String, secret: String = Env.internalServiceToken): String {
        return MessageSignature.of(
            secret = secret,
            topic = UsageKafkaConfig.USAGE_RESULTS_TOPIC,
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

    fun outboxStatus(id: Long): String {
        return orderDatabase
            .sql("SELECT status FROM coupon_commands WHERE id = ?")
            .param(id)
            .query(String::class.java)
            .single()
    }

    fun outboxCount(status: String): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM coupon_commands WHERE status = ?")
            .param(status)
            .query(Int::class.java)
            .single()
    }

    fun <T> whileCouponStopped(block: () -> T): T {
        val registry = Env.couponApp.getBean(KafkaListenerEndpointRegistry::class.java)
        try {
            return whileStopped(registry, COUPON_USAGE_GROUP, block)
        } finally {
            Env.awaitAssignedPartitions(registry, COUPON_ASSIGNED_PARTITIONS)
        }
    }

    fun <T> whileResultsStopped(block: () -> T): T {
        try {
            return whileStopped(kafkaListenerEndpointRegistry, UsageKafkaConfig.USAGE_RESULTS_GROUP, block)
        } finally {
            Env.awaitAssignedPartitions(kafkaListenerEndpointRegistry, COUPON_RESULT_PARTITIONS)
        }
    }

    private fun <T> whileStopped(registry: KafkaListenerEndpointRegistry, groupId: String, block: () -> T): T {
        val containers = registry.listenerContainers.filter { container -> container.groupId == groupId }
        containers.forEach { container -> container.stop() }
        try {
            return block()
        } finally {
            containers.forEach { container -> container.start() }
        }
    }

    fun skipPendingResults() {
        val group = UsageKafkaConfig.USAGE_RESULTS_GROUP
        val topic = UsageKafkaConfig.USAGE_RESULTS_TOPIC
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Env.kafka.bootstrapServers)).use { admin ->
            eventually {
                admin.describeConsumerGroups(listOf(group)).all().get().getValue(group).members().size shouldBe 0
            }
            val partitions = admin
                .describeTopics(listOf(topic))
                .allTopicNames()
                .get()
                .getValue(topic)
                .partitions()
                .map { partitionInfo -> TopicPartition(topic, partitionInfo.partition()) }
            val endOffsets = admin
                .listOffsets(partitions.associateWith { OffsetSpec.latest() })
                .all()
                .get()
            admin
                .alterConsumerGroupOffsets(
                    group,
                    endOffsets.mapValues { (_, endOffset) -> OffsetAndMetadata(endOffset.offset()) },
                ).all()
                .get()
        }
    }

    fun consumerLag(): Long {
        return AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Env.kafka.bootstrapServers)).use { admin ->
            val committed = admin
                .listConsumerGroupOffsets("notification")
                .partitionsToOffsetAndMetadata()
                .get()
            val partitions = admin
                .describeTopics(listOf("order-events"))
                .allTopicNames()
                .get()["order-events"]!!
                .partitions()
                .map { partitionInfo -> TopicPartition("order-events", partitionInfo.partition()) }
            val endOffsets = admin
                .listOffsets(partitions.associateWith { OffsetSpec.latest() })
                .all()
                .get()
            partitions.sumOf { partition ->
                endOffsets[partition]!!.offset() - (committed[partition]?.offset() ?: 0)
            }
        }
    }

    fun eventually(timeoutMs: Long = 15_000, block: () -> Unit) {
        val deadline = System.nanoTime() + Duration.ofMillis(timeoutMs).toNanos()
        while (true) {
            try {
                return block()
            } catch (error: AssertionError) {
                if (System.nanoTime() > deadline) {
                    throw error
                }
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    fun consistently(durationMs: Long, block: () -> Unit) {
        val deadline = System.nanoTime() + Duration.ofMillis(durationMs).toNanos()
        while (System.nanoTime() < deadline) {
            block()
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    fun inbox(orderId: Long): List<String?> {
        return Env.notificationDatabase
            .sql("SELECT type FROM inbox WHERE order_id = ? ORDER BY received_at, occurred_at")
            .param(orderId)
            .query(String::class.java)
            .list()
    }

    fun notificationStatus(orderId: Long): List<Pair<String, String>> {
        return Env.notificationDatabase
            .sql("SELECT type, status FROM notifications WHERE order_id = ? ORDER BY id")
            .param(orderId)
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getString(2) }
            .list()
    }

    fun <T> concurrently(threadCount: Int, task: (Int) -> T): List<T> {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threadCount)
        val futures = (0 until threadCount).map { index ->
            pool.submit<T> {
                start.await()
                task(index)
            }
        }
        start.countDown()
        val results = futures.map { future -> future.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        pool.shutdown()
        return results
    }

    fun lockWaiters(table: String): Int {
        return Env.couponDatabase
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

    fun rawProducer(): KafkaProducer<String, String> {
        return KafkaProducer<String, String>(
            mapOf(
                "bootstrap.servers" to Env.kafka.bootstrapServers,
                "key.serializer" to StringSerializer::class.java,
                "value.serializer" to StringSerializer::class.java,
            ),
        )
    }

    fun stock(productId: Long): Int {
        return orderDatabase
            .sql("SELECT COALESCE(SUM(stock), 0) FROM skus WHERE product_id = ?")
            .param(productId)
            .query(Int::class.java)
            .single()
    }

    fun skuStock(skuId: Long): Int {
        return orderDatabase
            .sql("SELECT stock FROM skus WHERE id = ?")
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
            .sql("SELECT payload FROM product_events WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query(String::class.java)
            .list()
            .map { payload -> jacksonObjectMapper().readTree(payload) }
    }

    fun units(orderId: Long): List<OrderUnitResult> {
        return getOrderService(OrderQuery(orderId = orderId)).units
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
            .sql("SELECT payload FROM order_events WHERE order_id = ? AND type = ? ORDER BY id")
            .params(orderId, type)
            .query(String::class.java)
            .list()
            .map { payload -> jacksonObjectMapper().readTree(payload).get("data") }
    }

    fun eventItems(data: JsonNode): List<Pair<Long, Int>> {
        return data.get("items").values().map { item -> item.get("productId").asLong() to item.get("quantity").asInt() }
    }

    fun outboxRows(): List<Triple<String, String, Int>> {
        return orderDatabase
            .sql("SELECT command, status, attempts FROM coupon_commands ORDER BY id")
            .query { resultSet, _ -> Triple(resultSet.getString(1), resultSet.getString(2), resultSet.getInt(3)) }
            .list()
    }
}
