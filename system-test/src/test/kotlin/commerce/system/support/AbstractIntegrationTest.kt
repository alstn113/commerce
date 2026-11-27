package commerce.system.support

import commerce.notification.application.DispatchNotificationsService
import commerce.notification.infra.sender.FakeMessageSender
import commerce.order.OrderApplication
import commerce.order.cancel.application.CancelHeldOrdersService
import commerce.order.cancel.application.CancelOrderService
import commerce.order.cart.application.AddCartItemService
import commerce.order.cart.application.ChangeCartItemQuantityService
import commerce.order.cart.application.GetCartService
import commerce.order.cart.application.dto.AddCartItemCommand
import commerce.order.order.application.ExpireUnpaidOrdersService
import commerce.order.order.application.GetOrderService
import commerce.order.order.application.PlaceOrderService
import commerce.order.order.application.dto.OrderQuery
import commerce.order.order.application.dto.OrderUnitResult
import commerce.order.order.application.dto.PaymentAttemptResult
import commerce.order.order.application.dto.PlaceOrderCommand
import commerce.order.outbox.application.RelayOrderEventsService
import commerce.order.outbox.infra.coupon.CouponHttp
import commerce.order.outbox.infra.coupon.RestCouponHttp
import commerce.order.payment.application.ConfirmPaymentService
import commerce.order.payment.application.PreparePaymentService
import commerce.order.payment.application.RelayCouponCommandsService
import commerce.order.payment.application.dto.ConfirmPaymentCommand
import commerce.order.payment.application.dto.PayOutcome
import commerce.order.payment.application.dto.PayResult
import commerce.order.payment.application.dto.PreparePaymentCommand
import commerce.order.payment.infra.tosspayments.FakeTossPayments
import commerce.order.product.application.ChangeProductPriceService
import commerce.order.product.application.CreateProductService
import commerce.order.product.application.dto.CreateProductCommand
import commerce.order.reconciliation.application.ReconcilePaymentsService
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.OffsetSpec
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@SpringBootTest(
    classes = [OrderApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["commerce.jobs-enabled=false"],
)
@Import(TestBeans::class)
@ActiveProfiles(Env.TEST_PROFILE)
abstract class AbstractIntegrationTest {
    @Autowired lateinit var orderDatabase: JdbcClient

    @Autowired lateinit var createProductService: CreateProductService

    @Autowired lateinit var changeProductPriceService: ChangeProductPriceService

    @Autowired lateinit var addCartItemService: AddCartItemService

    @Autowired lateinit var changeCartItemQuantityService: ChangeCartItemQuantityService

    @Autowired lateinit var getCartService: GetCartService

    @Autowired lateinit var placeOrderService: PlaceOrderService

    @Autowired lateinit var getOrderService: GetOrderService

    @Autowired lateinit var expireUnpaidOrdersService: ExpireUnpaidOrdersService

    @Autowired lateinit var preparePaymentService: PreparePaymentService

    @Autowired lateinit var confirmPaymentService: ConfirmPaymentService

    @Autowired lateinit var reconcilePaymentsService: ReconcilePaymentsService

    @Autowired lateinit var cancelHeldOrdersService: CancelHeldOrdersService

    @Autowired lateinit var cancelOrderService: CancelOrderService

    @Autowired lateinit var relayCouponCommandsService: RelayCouponCommandsService

    @Autowired lateinit var relayOrderEventsService: RelayOrderEventsService

    @Autowired lateinit var faultyCouponHttp: FaultyCouponHttp

    @Autowired lateinit var fakeTossPayments: FakeTossPayments

    @Autowired lateinit var faultyEventPublisher: FaultyEventPublisher

    @Autowired lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    val notificationCircuitBreakerRegistry: CircuitBreakerRegistry
        get() {
            return Env.notificationApp.getBean(CircuitBreakerRegistry::class.java)
        }

    val fakeMessageSender: FakeMessageSender
        get() {
            return Env.notificationApp.getBean(FakeMessageSender::class.java)
        }

    val dispatchNotificationsService: DispatchNotificationsService
        get() {
            return Env.notificationApp.getBean(DispatchNotificationsService::class.java)
        }

    val coupon: CouponHttp by lazy {
        RestCouponHttp(
            baseUrl = Env.couponUrl,
            internalServiceToken = Env.internalServiceToken,
        )
    }

    val couponApi by lazy { Http { Env.couponUrl } }

    companion object {
        private const val ORDER_ID_RANGE = 1_000_000L
        private const val RELAY_ROUNDS = 50
        private const val CONCURRENT_TIMEOUT_SECONDS = 30L
        private const val POLL_INTERVAL_MILLIS = 100L
        private const val OPERATOR_USER_ID = 0L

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
        DataCleaner.clean(orderDatabase)
        orderDatabase
            .sql("ALTER TABLE orders AUTO_INCREMENT = ${orderIdBase.addAndGet(ORDER_ID_RANGE)}")
            .update()
        DataCleaner.clean(Env.notificationDatabase)
        DataCleaner.clean(Env.couponDatabase)
        DataCleaner.clean(Env.userDatabase)
        Env.redis.execInContainer("redis-cli", "FLUSHALL")
        TestClock.reset()
        faultyCouponHttp.reset()
        fakeTossPayments.reset()
        faultyEventPublisher.failNext.set(0)
        fakeMessageSender.reset()
        circuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
        notificationCircuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    fun product(
        price: Long,
        stock: Int = 100,
    ): Long {
        return createProductService(
            CreateProductCommand(
                name = "p$price",
                price = price,
                stock = stock,
            ),
        )
    }

    fun orderOf(
        userId: Long,
        vararg lines: Pair<Long, Int>,
    ): Long {
        lines.forEach { (productId, quantity) ->
            addCartItemService(
                AddCartItemCommand(
                    userId = userId,
                    productId = productId,
                    quantity = quantity,
                ),
            )
        }
        return placeOrderService(PlaceOrderCommand(userId = userId))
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
        val response = couponApi.asUser(OPERATOR_USER_ID).post(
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

    fun issue(
        templateId: Long,
        userId: Long,
    ): HttpResult {
        return couponApi.asUser(userId).post("/coupon-templates/$templateId/issue")
    }

    fun issued(
        templateId: Long,
        userId: Long,
    ): Long {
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

    fun pay(
        orderId: Long,
        userId: Long,
        userCouponId: Long? = null,
    ): PayResult {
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
            if (relayCouponCommandsService() == 0) {
                return
            }
        }
        error("쿠폰 명령 outbox를 ${RELAY_ROUNDS}바퀴 안에 비우지 못함")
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

    fun eventually(
        timeoutMs: Long = 15_000,
        block: () -> Unit,
    ) {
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

    fun inbox(orderId: Long): List<String?> {
        return Env.notificationDatabase
            .sql("SELECT type FROM inbox WHERE order_id = ? ORDER BY seq")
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

    fun <T> concurrently(
        threadCount: Int,
        task: (Int) -> T,
    ): List<T> {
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
            .sql("SELECT stock FROM products WHERE id = ?")
            .param(productId)
            .query(Int::class.java)
            .single()
    }

    fun units(orderId: Long): List<OrderUnitResult> {
        return getOrderService(OrderQuery(orderId = orderId)).units
    }

    fun paidOrder(
        userCouponId: Long?,
        vararg lines: Pair<Long, Int>,
    ): Pair<Long, String> {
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

    fun outboxRows(): List<Triple<String, String, Int>> {
        return orderDatabase
            .sql("SELECT command, status, attempts FROM outbox ORDER BY id")
            .query { resultSet, _ -> Triple(resultSet.getString(1), resultSet.getString(2), resultSet.getInt(3)) }
            .list()
    }
}
