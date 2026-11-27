package commerce.system.support

import commerce.coupon.CouponApplication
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
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import commerce.order.reconciliation.domain.*
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.containers.MySQLContainer
import java.sql.DriverManager

/** MySQL 한 컨테이너에 DB 두 개. 쿠폰 서비스는 같은 JVM에서 다른 포트로 뜹니다(둘 사이는 진짜 HTTP). */
object Env {
    val mysql: MySQLContainer<*> = MySQLContainer("mysql:8.4")
        .withDatabaseName("order_db").withUsername("root").withPassword("root")
        .also { it.start() }
        .also { c -> DriverManager.getConnection(c.jdbcUrl, "root", "root").use {
            it.createStatement().execute("CREATE DATABASE coupon_db")
            it.createStatement().execute("CREATE DATABASE notification_db")
        } }

    /** 선착순 쿠폰 응모 판정용(쿠폰 서비스). 테스트마다 비웁니다. */
    val redis: org.testcontainers.containers.GenericContainer<*> = org.testcontainers.containers.GenericContainer("redis:7.4-alpine")
        .withExposedPorts(6379).also { it.start() }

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

    val couponApp: ServletWebServerApplicationContext = (SpringApplicationBuilder(CouponApplication::class.java)
        .properties("spring.config.name=coupon")
        .initializers(ApplicationContextInitializer<GenericApplicationContext> { it.beanFactory.registerSingleton("clock", TestClock) })
        .run("--server.port=0", "--spring.datasource.url=${url("coupon_db")}", "--coupon.jobs-enabled=false",
            "--coupon.first-come.admit-per-second=3", // 대기열 테스트: 1초에 3명씩 입장
            "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
            "--spring.data.redis.host=${redis.host}", "--spring.data.redis.port=${redis.getMappedPort(6379)}") as ServletWebServerApplicationContext)
        .also { ctx -> // 선착순 발급 소비자가 파티션을 받을 때까지(안 기다리면 첫 응모 테스트가 시간 초과)
            val registry = ctx.getBean(org.springframework.kafka.config.KafkaListenerEndpointRegistry::class.java)
            val end = System.currentTimeMillis() + 60_000
            while (registry.listenerContainers.sumOf { it.assignedPartitions?.size ?: 0 } < 3 && System.currentTimeMillis() < end) Thread.sleep(200)
        }

    val couponUrl = "http://localhost:${couponApp.webServer!!.port}"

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
