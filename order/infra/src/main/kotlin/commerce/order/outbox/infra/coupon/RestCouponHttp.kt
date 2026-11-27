package commerce.order.outbox.infra.coupon

import commerce.order.outbox.infra.coupon.dto.CouponResponse
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import java.time.Duration

class RestCouponHttp(baseUrl: String) : CouponHttp {
    private val rest = RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(Duration.ofSeconds(1))
            setReadTimeout(Duration.ofSeconds(3))
        })
        .build()

    override fun post(path: String, body: Map<String, Any?>) = call { rest.post().uri(path).body(body) }
    override fun get(path: String) = call { rest.get().uri(path) }

    @Suppress("UNCHECKED_CAST")
    private fun call(req: () -> RestClient.RequestHeadersSpec<*>): CouponResponse = try {
        req().exchange { _, res ->
            val map = runCatching { res.bodyTo(Map::class.java) as Map<String, Any?>? }.getOrNull() ?: emptyMap()
            CouponResponse(res.statusCode.value(), map)
        }!!
    } catch (e: ResourceAccessException) {
        throw CouponUnavailableException(e)
    }
}
