package commerce.order

import commerce.coupon.CouponApplication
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
        .also { c -> DriverManager.getConnection(c.jdbcUrl, "root", "root").use { it.createStatement().execute("CREATE DATABASE coupon_db") } }

    // 시간은 UTC로 고정: JVM 시간대가 달라도 DATETIME 왕복과 만료 비교가 어긋나지 않게.
    fun url(db: String) = mysql.jdbcUrl.replace("/order_db", "/$db") +
        (if (mysql.jdbcUrl.contains('?')) "&" else "?") + "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"

    val couponApp: ServletWebServerApplicationContext = SpringApplicationBuilder(CouponApplication::class.java)
        .properties("spring.config.name=coupon")
        .initializers(ApplicationContextInitializer<GenericApplicationContext> { it.beanFactory.registerSingleton("clock", TestClock) })
        .run("--server.port=0", "--spring.datasource.url=${url("coupon_db")}") as ServletWebServerApplicationContext

    val couponUrl = "http://localhost:${couponApp.webServer.port}"
    val couponDb: JdbcClient = JdbcClient.create(DriverManagerDataSource(url("coupon_db"), "root", "root"))
}

/** 쿠폰 서비스로 가는 호출에 장애를 끼웁니다. */
class FaultyCouponClient(private val delegate: CouponClient) : CouponClient {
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

@TestConfiguration
class TestBeans {
    @Bean @Primary fun testClock(): Clock = TestClock
    @Bean @Primary fun testCouponClient(props: CommerceProps) = FaultyCouponClient(HttpCouponClient(props.couponBaseUrl))
    @Bean @Primary fun testPaymentGateway() = FakePaymentGateway(TestClock)
}

@SpringBootTest(properties = ["commerce.jobs-enabled=false"])
@Import(TestBeans::class)
abstract class IntegrationTest {
    @Autowired lateinit var db: JdbcClient
    @Autowired lateinit var orders: OrderService
    @Autowired lateinit var payments: PaymentService
    @Autowired lateinit var cancels: CancelService
    @Autowired lateinit var relay: OutboxRelay
    @Autowired lateinit var couponFaults: FaultyCouponClient
    @Autowired lateinit var pg: FakePaymentGateway

    /** 테스트가 직접 쿠폰 서비스를 부를 때(관리 API·상태 확인). 장애 주입을 거치지 않습니다. */
    val coupon: CouponClient by lazy { HttpCouponClient(Env.couponUrl) }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun props(r: DynamicPropertyRegistry) {
            r.add("spring.datasource.url") { Env.url("order_db") }
            r.add("spring.datasource.username") { "root" }
            r.add("spring.datasource.password") { "root" }
            r.add("commerce.coupon-base-url") { Env.couponUrl }
        }
    }

    @BeforeEach
    fun clean() {
        listOf("products", "cart_items", "orders", "order_items", "order_units", "payment_attempts", "outbox")
            .forEach { db.sql("TRUNCATE TABLE $it").update() }
        listOf("coupon_templates", "coupon_template_stats", "user_coupons", "coupon_usages", "coupon_usage_commands")
            .forEach { Env.couponDb.sql("TRUNCATE TABLE $it").update() }
        TestClock.reset()
        couponFaults.reset()
        pg.reset()
    }

    // ---- 도우미 ----

    fun product(price: Long, stock: Int = 100) = orders.createProduct("p$price", price, stock)

    fun orderOf(userId: Long, vararg lines: Pair<Long, Int>): Long {
        lines.forEach { orders.addToCart(userId, it.first, it.second) }
        return orders.placeOrder(userId)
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

    fun orderStatus(orderId: Long) = orders.order(orderId)["status"]

    @Suppress("UNCHECKED_CAST")
    fun attempts(orderId: Long) = orders.order(orderId)["attempts"] as List<Map<String, Any?>>

    /** 사용자가 토스 결제창에서 인증을 마침 → successUrl로 받는 paymentKey */
    fun widget(p: PayResult): String = pg.authenticate(p.attemptId!!, p.amount!!)

    /** 결제창을 거쳐 confirm까지(사용자가 결제창에서 바로 성공했다고 가정). */
    fun pay(orderId: Long, userId: Long, userCouponId: Long? = null): PayResult {
        val p = payments.prepare(orderId, userId, userCouponId)
        if (p.status != 200) return p
        return payments.confirm(orderId, userId, p.attemptId!!, widget(p), p.amount!!)
    }

    fun paymentKey(attemptId: String) =
        db.sql("SELECT payment_key FROM payment_attempts WHERE id = ?").param(attemptId).query(String::class.java).single()

    /** outbox가 빌 때까지 릴레이(재시도 대기 중인 행은 시간을 돌려야 나갑니다). */
    fun relayAll() { repeat(10) { if (relay.relayOnce() == 0) return } }

    fun outboxRows() = db.sql("SELECT command, status, attempts FROM outbox ORDER BY id")
        .query { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getInt(3)) }.list()
}
