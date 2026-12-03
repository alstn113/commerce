package com.commerce.order.config

import com.commerce.order.payment.infra.tosspayments.FakeTossControlClient
import com.commerce.order.payment.infra.tosspayments.RestTossPaymentsClient
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import java.net.URI

@Configuration(proxyBeanMethods = false)
class TossPaymentsConfig {
    @Bean
    @Profile("!local & !test")
    fun tossPayments(@Value("\${commerce.toss-secret-key}") secretKey: String): RestTossPaymentsClient {
        require(secretKey.isNotBlank()) { "토스페이먼츠 시크릿 키를 설정해 주세요." }
        return RestTossPaymentsClient("https://api.tosspayments.com", secretKey)
    }

    @Bean
    @Profile("local", "test")
    fun localTossPayments(
        @Value("\${commerce.toss-base-url:http://127.0.0.1:19091}") baseUrl: URI,
    ): RestTossPaymentsClient {
        return RestTossPaymentsClient(loopback(baseUrl), LOCAL_SECRET)
    }

    @Bean
    @Profile("local", "test")
    fun fakeTossControl(
        @Value("\${commerce.toss-base-url:http://127.0.0.1:19091}") baseUrl: URI,
    ): FakeTossControlClient {
        return FakeTossControlClient(loopback(baseUrl), LOCAL_SECRET)
    }

    private fun loopback(uri: URI): String {
        require(uri.scheme == "http" && uri.host in setOf("127.0.0.1", "localhost", "[::1]")) {
            "가짜 결제 업체는 루프백 주소로 설정해 주세요."
        }
        return uri.toString()
    }

    companion object {
        private const val LOCAL_SECRET = "local-toss-secret"
    }
}
