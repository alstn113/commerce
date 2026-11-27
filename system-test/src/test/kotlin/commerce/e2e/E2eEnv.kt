package commerce.e2e

import commerce.coupon.CouponApplication
import commerce.notification.NotificationApplication
import commerce.order.OrderApplication
import commerce.order.payment.infra.toss.FakeTossPayments
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.testcontainers.containers.MySQLContainer
import org.testcontainers.kafka.KafkaContainer
import java.sql.DriverManager
import java.time.Clock
import java.time.Duration

/**
 * E2E 환경: 운영처럼 서비스 넷을 따로 띄웁니다. 주문 서버 2대 + 쿠폰 + 알림, 배치(스케줄러)는 모두 켬, 시계는 진짜.
 * 다른 통합 테스트(Env)와 토픽·DB가 섞이지 않게 MySQL과 Kafka도 따로 씁니다.
 * 바뀌는 시간 설정만 줄였습니다: 결제 제한 20초(만료 흐름, 기계가 바빠도 다른 흐름이 먼저 만료되지 않을 만큼), 결과 불명 재조회 2초.
 * 가짜 토스는 한 벌을 두 주문 서버가 함께 씁니다(진짜 토스도 서버가 몇 대든 하나).
 */
object E2eEnv {
    val mysql: MySQLContainer<*> = MySQLContainer("mysql:8.4").withDatabaseName("order_db").withUsername("root").withPassword("root")
        .also { it.start() }
        .also { c -> DriverManager.getConnection(c.jdbcUrl, "root", "root").use {
            it.createStatement().execute("CREATE DATABASE coupon_db")
            it.createStatement().execute("CREATE DATABASE notification_db")
        } }

    val kafka: KafkaContainer = KafkaContainer("apache/kafka:4.1.1").also { k ->
        k.start()
        org.apache.kafka.clients.admin.AdminClient.create(mapOf("bootstrap.servers" to k.bootstrapServers)).use {
            it.createTopics(listOf(org.apache.kafka.clients.admin.NewTopic("order-events", 3, 1))).all().get()
        }
    }

    val redis: org.testcontainers.containers.GenericContainer<*> = org.testcontainers.containers.GenericContainer("redis:7.4-alpine")
        .withExposedPorts(6379).also { it.start() }

    private fun url(db: String) = mysql.jdbcUrl.replace("/order_db", "/$db") +
        (if (mysql.jdbcUrl.contains('?')) "&" else "?") + "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"

    val pg = FakeTossPayments(Clock.systemUTC(), Duration.ZERO)

    private fun port(ctx: ServletWebServerApplicationContext) = "http://localhost:${ctx.webServer!!.port}"

    val coupon: String = port(SpringApplicationBuilder(CouponApplication::class.java).properties("spring.config.name=coupon")
        .run("--server.port=0", "--spring.datasource.url=${url("coupon_db")}", "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
            "--spring.data.redis.host=${redis.host}", "--spring.data.redis.port=${redis.getMappedPort(6379)}") as ServletWebServerApplicationContext)

    val notification: String = port(SpringApplicationBuilder(NotificationApplication::class.java).properties("spring.config.name=notification")
        .run("--server.port=0", "--spring.datasource.url=${url("notification_db")}", "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}")
        as ServletWebServerApplicationContext)

    /** 주문 서버 2대. 같은 DB·Kafka·쿠폰 서비스를 씁니다. 배치는 둘 다 돌리고, 한 대만 돌아야 하는 것은 앱이 스스로 거릅니다. */
    val orders: List<String> = (1..2).map {
        port(SpringApplicationBuilder(OrderApplication::class.java)
            .initializers(ApplicationContextInitializer<GenericApplicationContext> { c -> c.beanFactory.registerSingleton("tossPayments", pg) })
            .run(
                "--server.port=0", "--spring.datasource.url=${url("order_db")}", "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                "--commerce.coupon-base-url=$coupon", "--commerce.dev-endpoints=true",
                "--commerce.pay-limit=20s", "--commerce.reconcile-after=2s", "--commerce.relay-workers=2",
            ) as ServletWebServerApplicationContext)
    }
}
