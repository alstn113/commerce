package commerce.order.outbox.infra.coupon

import commerce.order.outbox.infra.coupon.dto.CouponResponse
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import java.time.Duration

class RestCouponHttp(
    baseUrl: String,
    internalServiceToken: String,
) : CouponHttp {
    private val restClient = RestClient
        .builder()
        .baseUrl(baseUrl)
        .defaultHeader(INTERNAL_SERVICE_TOKEN_HEADER, internalServiceToken)
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(CONNECT_TIMEOUT)
                setReadTimeout(READ_TIMEOUT)
            },
        ).build()

    override fun post(
        path: String,
        body: Map<String, Any?>,
    ): CouponResponse {
        return call { restClient.post().uri(path).body(body) }
    }

    override fun get(path: String): CouponResponse {
        return call { restClient.get().uri(path) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun call(request: () -> RestClient.RequestHeadersSpec<*>): CouponResponse {
        return try {
            val response = request().exchange { _, clientResponse ->
                val body = runCatching { clientResponse.bodyTo(Map::class.java) as Map<String, Any?>? }.getOrNull()
                CouponResponse(
                    status = clientResponse.statusCode.value(),
                    body = body ?: emptyMap(),
                )
            }
            checkNotNull(response)
        } catch (exception: ResourceAccessException) {
            throw CouponUnavailableException(exception)
        }
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(1)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(3)
    }
}
