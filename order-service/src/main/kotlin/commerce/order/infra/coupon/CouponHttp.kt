package commerce.order.infra.coupon

import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.client.ResourceAccessException
import java.time.Duration

data class CouponResponse(val status: Int, val body: Map<String, Any?>) {
    val ok get() = status == 200
}

/** 응답을 못 받음. 쿠폰 서비스가 처리했는지 모릅니다. */
class CouponUnavailableException(cause: Throwable? = null) : RuntimeException("coupon service unavailable", cause)

/** 쿠폰 서비스 내부 API의 전송 계층(경로·본문·상태 코드). 해석은 HttpCouponAdapter가 합니다. 테스트는 여기에 장애를 끼웁니다. */
interface CouponHttp {
    fun post(path: String, body: Map<String, Any?>): CouponResponse
    fun get(path: String): CouponResponse
}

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
