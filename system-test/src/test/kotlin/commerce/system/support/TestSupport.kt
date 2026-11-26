package commerce.system.support

import commerce.coupon.CouponApplication
import commerce.order.CommerceProps
import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.infra.kafka.*
import commerce.order.presentation.*
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.context.support.GenericApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.MySQLContainer
import java.sql.DriverManager
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference

fun Instant.ts(): java.sql.Timestamp = java.sql.Timestamp.from(this)

/** 두 서비스가 함께 보는 시계. 테스트가 시간을 앞으로 돌립니다. */
object TestClock : Clock() {
    private val now = AtomicReference(Instant.parse("2026-11-26T03:00:00Z"))
    fun reset() = now.set(Instant.parse("2026-11-26T03:00:00Z"))
    fun advance(d: Duration) { now.updateAndGet { it.plus(d) } }
    override fun instant(): Instant = now.get()
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?) = this
}

/** MySQL 한 컨테이너에 DB 두 개. 쿠폰 서비스는 같은 JVM에서 다른 포트로 뜹니다(둘 사이는 진짜 HTTP). */
object Env {
    val mysql: MySQLContainer<*> = MySQLContainer("mysql:8.4")
        .withDatabaseName("order_db").withUsername("root").withPassword("root")
        .also { it.start() }
        .also { c -> DriverManager.getConnection(c.jdbcUrl, "root", "root").use {
            it.createStatement().execute("CREATE DATABASE coupon_db")
            it.createStatement().execute("CREATE DATABASE notification_db")
        } }

    val kafka: org.testcontainers.kafka.KafkaContainer = org.testcontainers.kafka.KafkaContainer("apache/kafka:4.1.1").also { k ->
        k.start()
        // 토픽을 먼저 만들어 둬야 소비자가 처음부터 파티션 3개를 받습니다(운영에서는 주문 서비스의 NewTopic이 만듦).
        org.apache.kafka.clients.admin.AdminClient.create(mapOf("bootstrap.servers" to k.bootstrapServers)).use {
            it.createTopics(listOf(org.apache.kafka.clients.admin.NewTopic("order-events", 3, 1))).all().get()
        }
    }

    // 시간은 UTC로 고정: JVM 시간대가 달라도 DATETIME 왕복과 만료 비교가 어긋나지 않게.
    fun url(db: String) = mysql.jdbcUrl.replace("/order_db", "/$db") +
        (if (mysql.jdbcUrl.contains('?')) "&" else "?") + "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"

    val couponApp: ServletWebServerApplicationContext = SpringApplicationBuilder(CouponApplication::class.java)
        .properties("spring.config.name=coupon")
        .initializers(ApplicationContextInitializer<GenericApplicationContext> { it.beanFactory.registerSingleton("clock", TestClock) })
        .run("--server.port=0", "--spring.datasource.url=${url("coupon_db")}") as ServletWebServerApplicationContext

    val couponUrl = "http://localhost:${couponApp.webServer.port}"

    /** 알림 서비스: order-events를 소비. 발송 작업은 테스트가 직접 부릅니다. */
    val notificationApp: ServletWebServerApplicationContext = (SpringApplicationBuilder(commerce.notification.NotificationApplication::class.java)
        .properties("spring.config.name=notification")
        .initializers(ApplicationContextInitializer<GenericApplicationContext> { it.beanFactory.registerSingleton("clock", TestClock) })
        .run(
            "--server.port=0", "--spring.datasource.url=${url("notification_db")}",
            "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}", "--notification.jobs-enabled=false",
        ) as ServletWebServerApplicationContext)
        .also { ctx ->
            // 소비자 그룹 합류(리밸런스)가 끝나 파티션을 받을 때까지 기다립니다. 안 기다리면 첫 테스트가 시간 초과.
            val registry = ctx.getBean(org.springframework.kafka.config.KafkaListenerEndpointRegistry::class.java)
            val end = System.currentTimeMillis() + 60_000
            while (registry.listenerContainers.sumOf { it.assignedPartitions?.size ?: 0 } < 3 && System.currentTimeMillis() < end) Thread.sleep(200)
        }
    val notificationDb: JdbcClient = JdbcClient.create(DriverManagerDataSource(url("notification_db"), "root", "root"))
    val couponDb: JdbcClient = JdbcClient.create(DriverManagerDataSource(url("coupon_db"), "root", "root"))
}

/** 쿠폰 서비스로 가는 호출에 장애를 끼웁니다. */
class FaultyCouponHttp(private val delegate: CouponHttp) : CouponHttp {
    enum class Mode { FAIL_BEFORE, LOSE_RESPONSE, CRASH }

    private val rules = ConcurrentLinkedQueue<Pair<String, Mode>>()
    @Volatile var afterReserve: (() -> Unit)? = null
    /** 다음 한 번의 호출 직전에 실행(경로 일부가 맞을 때) */
    @Volatile var beforeOnce: Pair<String, () -> Unit>? = null

    fun fail(pathPart: String, mode: Mode) = rules.add(pathPart to mode)
    fun reset() { rules.clear(); afterReserve = null; beforeOnce = null }

    override fun post(path: String, body: Map<String, Any?>): CouponResponse {
        beforeOnce?.takeIf { path.contains(it.first) }?.let { beforeOnce = null; it.second() }
        val rule = rules.firstOrNull { path.contains(it.first) }?.also { rules.remove(it) }
        if (rule?.second == Mode.FAIL_BEFORE) throw CouponUnavailableException()
        if (rule?.second == Mode.CRASH) throw IllegalStateException("예상 밖 오류(직렬화·버그 등)")
        val res = delegate.post(path, body)
        if (path.endsWith("/reserve")) afterReserve?.invoke()
        if (rule?.second == Mode.LOSE_RESPONSE) throw CouponUnavailableException()
        return res
    }

    override fun get(path: String) = delegate.get(path)
}

/** Kafka 발행에 장애를 끼웁니다. */
class FaultyEventPublisher(private val delegate: EventPublishPort) : EventPublishPort {
    val failNext = java.util.concurrent.atomic.AtomicInteger()
    override fun publish(key: String, value: String): java.util.concurrent.CompletableFuture<*> {
        if (failNext.getAndUpdate { maxOf(0, it - 1) } > 0) return java.util.concurrent.CompletableFuture.failedFuture<Unit>(IllegalStateException("broker unavailable"))
        return delegate.publish(key, value)
    }
}

@TestConfiguration
class TestBeans {
    @Bean @Primary fun testEventPublisher(kafka: KafkaEventPublisher) = FaultyEventPublisher(kafka)
    @Bean @Primary fun testClock(): Clock = TestClock
    @Bean @Primary fun testCouponHttp(props: CommerceProps) = FaultyCouponHttp(RestCouponHttp(props.couponBaseUrl))
    @Bean @Primary fun testTossPayments() = FakeTossPayments(TestClock)
}

/**
 * 서버 전체 컨텍스트를 쓰는 테스트의 맨 위 기반 클래스(heymoa testing 규칙).
 * 애노테이션·@DynamicPropertySource는 여기에만 둡니다. 하위 클래스에 달면 컨텍스트 캐시 키가 갈라져 한 벌 더 뜹니다.
 * 포트를 열어(RANDOM_PORT) IT·ApiTest·AcceptanceTest가 같은 컨텍스트 하나를 나눕니다.
 */
@SpringBootTest(classes = [commerce.order.OrderApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = ["commerce.jobs-enabled=false"])
@Import(TestBeans::class)
abstract class AbstractIntegrationTest {
    @Autowired lateinit var db: JdbcClient
    @Autowired lateinit var createProduct: CreateProductService
    @Autowired lateinit var changeProductPrice: ChangeProductPriceService
    @Autowired lateinit var addCartItem: AddCartItemService
    @Autowired lateinit var changeCartItemQuantity: ChangeCartItemQuantityService
    @Autowired lateinit var getCart: GetCartService
    @Autowired lateinit var placeOrder: PlaceOrderService
    @Autowired lateinit var getOrder: GetOrderService
    @Autowired lateinit var expireUnpaidOrders: ExpireUnpaidOrdersService
    @Autowired lateinit var preparePayment: PreparePaymentService
    @Autowired lateinit var confirmPayment: ConfirmPaymentService
    @Autowired lateinit var reconcilePayments: ReconcilePaymentsService
    @Autowired lateinit var cancelHeldOrders: CancelHeldOrdersService
    @Autowired lateinit var cancelOrderService: CancelOrderService
    @Autowired lateinit var relayCouponCommands: RelayCouponCommandsService
    @Autowired lateinit var relayOrderEvents: RelayOrderEventsService
    @Autowired lateinit var couponFaults: FaultyCouponHttp
    @Autowired lateinit var pg: FakeTossPayments
    @Autowired lateinit var eventFaults: FaultyEventPublisher
    val sender get() = Env.notificationApp.getBean(commerce.notification.infra.sender.FakeMessageSender::class.java)
    val dispatcher get() = Env.notificationApp.getBean(commerce.notification.application.DispatchNotificationsService::class.java)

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
        TestClock.reset()
        couponFaults.reset()
        pg.reset()
        eventFaults.failNext.set(0)
        sender.reset()
    }

    // ---- 도우미 ----

    fun product(price: Long, stock: Int = 100) = createProduct("p$price", price, stock)

    /** 테스트에서 fault를 문자열로 쓰던 자리 */
    fun cancelOrder(orderId: Long, userId: Long, quantities: Map<Long, Int>?, fault: String) =
        cancelOrderService(orderId, userId, quantities, CancelFault.valueOf(fault))

    fun orderOf(userId: Long, vararg lines: Pair<Long, Int>): Long {
        lines.forEach { addCartItem(userId, it.first, it.second) }
        return placeOrder(userId)
    }

    fun template(
        type: String = "FIXED", value: Long = 3000, min: Long = 10_000, maxIssue: Int = 100,
        validDays: Int = 30, maxDiscount: Long? = null,
    ): Long = (coupon.post(
        "/coupon-templates",
        mapOf("name" to "t", "discountType" to type, "discountValue" to value, "maxDiscount" to maxDiscount,
            "minOrderAmount" to min, "maxIssueCount" to maxIssue, "validDays" to validDays),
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

    fun orderStatus(orderId: Long) = getOrder(orderId)["status"]

    @Suppress("UNCHECKED_CAST")
    fun attempts(orderId: Long) = getOrder(orderId)["attempts"] as List<Map<String, Any?>>

    /** 사용자가 토스 결제창에서 인증을 마침 → successUrl로 받는 paymentKey */
    fun widget(p: PayResult): String = pg.authenticate(p.attemptId!!, p.amount!!)

    /** 결제창을 거쳐 confirm까지(사용자가 결제창에서 바로 성공했다고 가정). */
    fun pay(orderId: Long, userId: Long, userCouponId: Long? = null): PayResult {
        val p = preparePayment(orderId, userId, userCouponId)
        if (p.status != 200) return p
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

    @Suppress("UNCHECKED_CAST")
    fun units(orderId: Long) = getOrder(orderId)["units"] as List<Map<String, Any?>>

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
