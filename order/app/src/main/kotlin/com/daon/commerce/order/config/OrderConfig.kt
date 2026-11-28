package com.daon.commerce.order.config

import com.daon.commerce.order.common.application.PaymentPolicy
import com.daon.commerce.order.ordering.application.OrderListPolicy
import com.daon.commerce.order.ordering.application.ProductSalesPolicy
import com.daon.commerce.order.outbox.infra.coupon.CouponClient
import com.daon.commerce.order.outbox.infra.coupon.RestCouponClient
import com.daon.commerce.order.outbox.infra.kafka.ORDER_EVENTS_TOPIC
import com.daon.commerce.order.payment.infra.tosspayments.FakeTossPayments
import com.daon.commerce.order.product.application.ProductReadPolicy
import com.zaxxer.hikari.HikariDataSource
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.kafka.config.TopicBuilder
import java.time.Clock

@Configuration
@EnableConfigurationProperties(
    CommerceProperties::class,
    OrderListProperties::class,
    ProductSalesProperties::class,
    ProductReadProperties::class,
)
class OrderConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    fun paymentPolicy(commerceProperties: CommerceProperties): PaymentPolicy {
        return PaymentPolicy(
            payLimit = commerceProperties.payLimit,
            reconcileAfter = commerceProperties.reconcileAfter,
            manualReviewAfter = commerceProperties.manualReviewAfter,
        )
    }

    @Bean
    fun orderListPolicy(orderListProperties: OrderListProperties): OrderListPolicy {
        return OrderListPolicy(queryTimeout = orderListProperties.queryTimeout)
    }

    @Bean
    fun productSalesPolicy(productSalesProperties: ProductSalesProperties): ProductSalesPolicy {
        return ProductSalesPolicy(
            maxWindow = productSalesProperties.maxWindow,
            defaultPageOrders = productSalesProperties.defaultPageOrders,
            maxPageOrders = productSalesProperties.maxPageOrders,
            maxTopLimit = productSalesProperties.maxTopLimit,
            pageConcurrency = productSalesProperties.pageConcurrency,
            topConcurrency = productSalesProperties.topConcurrency,
            queryTimeout = productSalesProperties.queryTimeout,
        )
    }

    @Bean
    fun productReadPolicy(
        productReadProperties: ProductReadProperties,
        productSalesProperties: ProductSalesProperties,
        dataSource: HikariDataSource,
    ): ProductReadPolicy {
        productReadProperties.requireWithin(
            connectionPoolSize = dataSource.maximumPoolSize,
            salesConcurrency = productSalesProperties.pageConcurrency + productSalesProperties.topConcurrency,
        )
        return ProductReadPolicy(
            lookupConcurrency = productReadProperties.lookupConcurrency,
            scanConcurrency = productReadProperties.scanConcurrency,
            searchConcurrency = productReadProperties.searchConcurrency,
            displayConcurrency = productReadProperties.displayConcurrency,
            queryTimeout = productReadProperties.queryTimeout,
            lookupQueryTimeout = productReadProperties.lookupQueryTimeout,
        )
    }

    @Bean
    @ConditionalOnMissingBean
    fun couponClient(commerceProperties: CommerceProperties): CouponClient {
        return RestCouponClient(
            baseUrl = commerceProperties.couponBaseUrl,
            internalServiceToken = commerceProperties.internalServiceToken,
        )
    }

    @Bean
    @Profile("local", "test")
    @ConditionalOnMissingBean
    fun tossPayments(clock: Clock, commerceProperties: CommerceProperties): FakeTossPayments {
        return FakeTossPayments(
            clock = clock,
            latency = commerceProperties.fakePgLatency,
        )
    }

    @Bean
    fun orderEventsTopic(): NewTopic {
        return TopicBuilder
            .name(ORDER_EVENTS_TOPIC)
            .partitions(ORDER_EVENTS_PARTITIONS)
            .replicas(1)
            .build()
    }

    companion object {
        const val ORDER_EVENTS_PARTITIONS = 3
    }
}
