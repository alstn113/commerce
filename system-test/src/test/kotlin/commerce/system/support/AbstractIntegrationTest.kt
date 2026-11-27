package commerce.system.support

import commerce.order.cancel.application.*
import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.common.presentation.api.*
import commerce.order.order.application.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.order.domain.*
import commerce.order.order.presentation.api.*
import commerce.order.outbox.application.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.outbox.infra.coupon.dto.*
import commerce.order.outbox.infra.kafka.*
import commerce.order.payment.application.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.dto.*
import commerce.order.payment.presentation.api.*
import commerce.order.product.application.*
import commerce.order.product.application.dto.*
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import commerce.order.reconciliation.domain.*
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

/**
 * 서버 전체 컨텍스트를 쓰는 테스트의 맨 위 기반 클래스(heymoa testing 규칙).
 * 애노테이션·@DynamicPropertySource는 여기에만 둡니다. 하위 클래스에 달면 컨텍스트 캐시 키가 갈라져 한 벌 더 뜹니다.
 * 포트를 열어(RANDOM_PORT) IT·ApiTest·AcceptanceTest가 같은 컨텍스트 하나를 나눕니다.
 */
@SpringBootTest(classes = [commerce.order.OrderApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = ["commerce.jobs-enabled=false"])
@Import(TestBeans::class)
abstract class AbstractIntegrationTest {
    @Autowired lateinit var db: JdbcClient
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
    @Autowired lateinit var couponFaults: FaultyCouponHttp
    @Autowired lateinit var pg: FakeTossPayments
    @Autowired lateinit var faultyEventPublisher: FaultyEventPublisher
    val fakeMessageSender get() = Env.notificationApp.getBean(commerce.notification.infra.sender.FakeMessageSender::class.java)
    val dispatchNotificationsService get() = Env.notificationApp.getBean(commerce.notification.application.DispatchNotificationsService::class.java)

    /** 테스트가 직접 쿠폰 서비스를 부를 때(관리 API·상태 확인). 장애 주입을 거치지 않습니다. */
    val coupon: CouponHttp by lazy { RestCouponHttp(Env.couponUrl) }

    companion object {
        val orderIdBase = java.util.concurrent.atomic.AtomicLong()

        @JvmStatic
        @DynamicPropertySource
        fun props(r: DynamicPropertyRegistry) {
            r.add("spring.datasource.url") { Env.url("order_db") }
            r.add("spring.datasource.username") { "root" }
            r.add("spring.datasource.password") { "root" }
            r.add("commerce.coupon-base-url") { Env.couponUrl }
            r.add("spring.kafka.bootstrap-servers") { Env.kafka.bootstrapServers }
        }
    }

    @BeforeEach
    fun clean() {
        DataCleaner.clean(db)
        // 테스트마다 주문 ID를 새 구간에서 시작: 앞 테스트의 사건이 늦게 소비돼도 이번 테스트의 주문과 섞이지 않게
        db.sql("ALTER TABLE orders AUTO_INCREMENT = ${orderIdBase.addAndGet(1_000_000)}").update()
        DataCleaner.clean(Env.notificationDb)
        DataCleaner.clean(Env.couponDb)
        Env.redis.execInContainer("redis-cli", "FLUSHALL") // 선착순 응모 판정 값(템플릿 ID가 다시 1부터)
        TestClock.reset()
        couponFaults.reset()
        pg.reset()
        faultyEventPublisher.failNext.set(0)
        fakeMessageSender.reset()
    }

    // ---- 도우미 ----

    fun product(price: Long, stock: Int = 100) = createProduct("p$price", price, stock)

    fun createProduct(
        name: String,
        price: Long,
        stock: Int,
    ): Long {
        return createProductService(
            CreateProductCommand(
                name = name,
                price = price,
                stock = stock,
            ),
        )
    }

    fun changeProductPrice(
        productId: Long,
        price: Long,
    ) {
        changeProductPriceService(
            ChangeProductPriceCommand(
                productId = productId,
                price = price,
            ),
        )
    }

    fun addCartItem(
        userId: Long,
        productId: Long,
        quantity: Int,
    ) {
        addCartItemService(
            AddCartItemCommand(
                userId = userId,
                productId = productId,
                quantity = quantity,
            ),
        )
    }

    fun changeCartItemQuantity(
        userId: Long,
        productId: Long,
        quantity: Int,
    ) {
        changeCartItemQuantityService(
            ChangeCartItemQuantityCommand(
                userId = userId,
                productId = productId,
                quantity = quantity,
            ),
        )
    }

    fun getCart(userId: Long): List<CartLine> {
        return getCartService(CartQuery(userId))
    }

    fun placeOrder(userId: Long): Long {
        return placeOrderService(PlaceOrderCommand(userId))
    }

    fun getOrder(orderId: Long): OrderResult {
        return getOrderService(OrderQuery(orderId))
    }

    fun expireUnpaidOrders(): Int {
        return expireUnpaidOrdersService()
    }

    fun preparePayment(
        orderId: Long,
        userId: Long,
        userCouponId: Long?,
    ): PayResult {
        return preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = userId,
                userCouponId = userCouponId,
            ),
        )
    }

    fun confirmPayment(
        orderId: Long,
        userId: Long,
        attemptId: String,
        paymentKey: String,
        amount: Long,
    ): PayResult {
        return confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = userId,
                attemptId = attemptId,
                paymentKey = paymentKey,
                amount = amount,
            ),
        )
    }

    fun reconcilePayments(): Int {
        return reconcilePaymentsService()
    }

    fun cancelHeldOrders(): Int {
        return cancelHeldOrdersService()
    }

    fun relayCouponCommands(): Int {
        return relayCouponCommandsService()
    }

    fun relayOrderEvents(): Int {
        return relayOrderEventsService()
    }

    /** 테스트에서 fault를 문자열로 쓰던 자리 */
    fun cancelOrder(orderId: Long, userId: Long, quantities: Map<Long, Int>?, fault: String): Long {
        return cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = userId,
                quantities = quantities,
                fault = CancelFault.valueOf(fault),
            ),
        )
    }

    fun orderOf(userId: Long, vararg lines: Pair<Long, Int>): Long {
        lines.forEach { addCartItem(userId, it.first, it.second) }
        return placeOrder(userId)
    }

    fun template(
        type: String = "FIXED", value: Long = 3000, min: Long = 10_000, maxIssue: Int = 100,
        validDays: Int = 30, maxDiscount: Long? = null, firstCome: Boolean = false, waitingRoom: Boolean = false,
    ): Long = (coupon.post(
        "/coupon-templates",
        mapOf("name" to "t", "discountType" to type, "discountValue" to value, "maxDiscount" to maxDiscount,
            "minOrderAmount" to min, "maxIssueCount" to maxIssue, "validDays" to validDays, "firstCome" to firstCome, "waitingRoom" to waitingRoom),
    ).body["templateId"] as Number).toLong()

    fun issue(templateId: Long, userId: Long) = coupon.post("/coupon-templates/$templateId/issue", mapOf("userId" to userId))
    fun issued(templateId: Long, userId: Long) = (issue(templateId, userId).body["userCouponId"] as Number).toLong()

    /** EXPIRED는 저장하지 않고 읽을 때 판정합니다(쿠폰 서비스 조회 API와 같은 규칙). */
    fun couponStatus(userCouponId: Long): String {
        val (status, expiresAt) = Env.couponDb.sql("SELECT status, expires_at FROM user_coupons WHERE id = ?").param(userCouponId)
            .query { rs, _ -> rs.getString(1) to rs.getTimestamp(2).toInstant() }.single()
        return if (status == "ISSUED" && !expiresAt.isAfter(TestClock.instant())) "EXPIRED" else status
    }

    fun usageStatus(usageId: String): String? =
        Env.couponDb.sql("SELECT status FROM coupon_usages WHERE usage_id = ?").param(usageId).query(String::class.java).optional().orElse(null)

    fun orderStatus(orderId: Long) = getOrder(orderId).status

    fun attempts(orderId: Long) = getOrder(orderId).attempts

    /** 사용자가 토스 결제창에서 인증을 마침 → successUrl로 받는 paymentKey */
    fun widget(p: PayResult): String = pg.authenticate(p.attemptId!!, p.amount!!)

    /** 결제창을 거쳐 confirm까지(사용자가 결제창에서 바로 성공했다고 가정). */
    fun pay(orderId: Long, userId: Long, userCouponId: Long? = null): PayResult {
        val p = preparePayment(orderId, userId, userCouponId)
        if (p.outcome != PayOutcome.READY) return p
        return confirmPayment(orderId, userId, p.attemptId!!, widget(p), p.amount!!)
    }

    fun paymentKey(attemptId: String) =
        db.sql("SELECT payment_key FROM payment_attempts WHERE id = ?").param(attemptId).query(String::class.java).single()

    /** outbox가 빌 때까지 릴레이(재시도 대기 중인 행은 시간을 돌려야 나갑니다). */
    /** 지금 보낼 차례인 쿠폰 명령을 다 보냅니다. 50바퀴 안에 못 비우면 실패(조용히 멈추지 않게). 재시도 대기 행은 시간이 와야 나갑니다. */
    fun relayAll() {
        repeat(50) { if (relayCouponCommands() == 0) return }
        error("쿠폰 명령 outbox를 50바퀴 안에 비우지 못함")
    }

    /** 알림 소비자 그룹이 order-events 끝까지 커밋했는지(지연 = 0). 중복·장애 테스트가 sleep 대신 이것을 봅니다. */
    fun consumerLag(): Long = org.apache.kafka.clients.admin.AdminClient.create(mapOf("bootstrap.servers" to Env.kafka.bootstrapServers)).use { admin ->
        val committed = admin.listConsumerGroupOffsets("notification").partitionsToOffsetAndMetadata().get()
        val parts = admin.describeTopics(listOf("order-events")).allTopicNames().get()["order-events"]!!.partitions()
            .map { org.apache.kafka.common.TopicPartition("order-events", it.partition()) }
        val ends = admin.listOffsets(parts.associateWith { org.apache.kafka.clients.admin.OffsetSpec.latest() }).all().get()
        parts.sumOf { ends[it]!!.offset() - (committed[it]?.offset() ?: 0) }
    }

    /** 비동기(Kafka 소비)를 기다립니다. */
    fun eventually(timeoutMs: Long = 15_000, block: () -> Unit) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            try { return block() } catch (e: AssertionError) { if (System.currentTimeMillis() > end) throw e }
            Thread.sleep(100)
        }
    }

    fun inbox(orderId: Long) = Env.notificationDb.sql("SELECT type FROM inbox WHERE order_id = ? ORDER BY seq")
        .param(orderId).query(String::class.java).list()

    fun notificationStatus(orderId: Long) = Env.notificationDb.sql("SELECT type, status FROM notifications WHERE order_id = ? ORDER BY id")
        .param(orderId).query { rs, _ -> rs.getString(1) to rs.getString(2) }.list()

    /** 같은 시작선에 세운 뒤 동시에 출발(시한 있음). "진짜 경합했는지"는 lockWaiters로 따로 증명합니다. */
    fun <T> concurrently(n: Int, task: (Int) -> T): List<T> {
        val start = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(n)
        val fs = (0 until n).map { i -> pool.submit<T> { start.await(); task(i) } }
        start.countDown()
        return fs.map { it.get(30, java.util.concurrent.TimeUnit.SECONDS) }.also { pool.shutdown() }
    }

    /** 지금 이 테이블의 잠금을 기다리는 트랜잭션 수(쿠폰 DB). heymoa의 awaitLockWaiters를 MySQL로. */
    fun lockWaiters(table: String) = Env.couponDb.sql(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks l ON l.ENGINE_LOCK_ID = w.BLOCKING_ENGINE_LOCK_ID WHERE l.OBJECT_NAME = ?",
    ).param(table).query(Int::class.java).single()

    fun rawProducer() = org.apache.kafka.clients.producer.KafkaProducer<String, String>(mapOf(
        "bootstrap.servers" to Env.kafka.bootstrapServers,
        "key.serializer" to org.apache.kafka.common.serialization.StringSerializer::class.java,
        "value.serializer" to org.apache.kafka.common.serialization.StringSerializer::class.java,
    ))

    fun stock(productId: Long) = db.sql("SELECT stock FROM products WHERE id = ?").param(productId).query(Int::class.java).single()

    fun units(orderId: Long) = getOrder(orderId).units

    /** 결제 완료까지 마친 주문과 그 사용 건 ID */
    fun paidOrder(userCouponId: Long?, vararg lines: Pair<Long, Int>): Pair<Long, String> {
        val o = orderOf(1, *lines)
        val r = pay(o, 1, userCouponId)
        check(r.code == "PAID") { r }
        relayAll()
        return o to "${r.attemptId}_$userCouponId"
    }

    fun outboxRows() = db.sql("SELECT command, status, attempts FROM outbox ORDER BY id")
        .query { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getInt(3)) }.list()
}
