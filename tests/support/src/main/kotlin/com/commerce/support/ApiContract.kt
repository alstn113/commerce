package com.commerce.support

import com.atlassian.oai.validator.OpenApiInteractionValidator
import com.atlassian.oai.validator.model.Request
import com.atlassian.oai.validator.model.SimpleRequest
import com.atlassian.oai.validator.model.SimpleResponse
import com.atlassian.oai.validator.report.ValidationReport
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.springframework.web.util.UriComponentsBuilder
import org.springframework.web.util.UriUtils
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

class ApiContract private constructor(val service: String) {
    private val specification = File(contractsDirectory(), "openapi/$service.yaml")
    private val validator = OpenApiInteractionValidator
        .createForSpecificationUrl(specification.toURI().toString())
        .build()

    fun routes(): Set<Route> {
        val paths = YAMLMapper().readTree(specification)["paths"]
        return paths
            .propertyNames()
            .flatMap { path ->
                paths[path]
                    .propertyNames()
                    .filter { method -> method in HTTP_METHODS }
                    .map { method -> Route(method.uppercase(), path) }
            }.toSet()
    }

    fun verifyRoutes(context: ConfigurableApplicationContext) {
        val implemented = routesOf(context)
        val declared = routes()
        val undocumented = implemented.filter { route -> declared.none { other -> other.sameAs(route) } }
        val unimplemented = declared.filter { route -> implemented.none { other -> other.sameAs(route) } }

        val differences =
            undocumented.map { route -> "코드에만 있음: $route" } + unimplemented.map { route -> "계약에만 있음: $route" }
        withClue("docs/contracts/openapi/$service.yaml과 컨트롤러의 경로·메서드가 다릅니다") {
            differences.sorted() shouldBe emptyList()
        }
    }

    // 왜: 요청이 틀려서 4xx를 받는 시험이 많으므로 요청 본문·매개변수는 서버가 받아들인(4xx 아닌) 호출만 계약대로인지 보고, 경로·메서드와 응답은 언제나 봄
    fun verify(call: Call) {
        val uri = UriComponentsBuilder.fromUriString(call.request.uri).build()
        val path = uri.path.orEmpty()
        if (path.startsWith(DEV_PREFIX)) {
            return
        }
        val request = requestOf(call, path, uri.queryParams)
        val response = SimpleResponse.Builder
            .status(call.response.status)
            .apply { call.response.contentType?.let { contentType -> withContentType(contentType) } }
            .withBody(call.response.body.orEmpty())
            .build()
        val reports = mutableListOf(validator.validateResponse(path, request.method, response))
        if (call.response.status < CLIENT_ERROR_STATUS) {
            reports += validator.validateRequest(request)
        }
        val errors = reports
            .flatMap { report -> report.messages }
            .filter { message -> message.level == ValidationReport.Level.ERROR }
            .filterNot { message -> isRejectedUnknownRoute(message, call.response.status) }
        if (errors.isNotEmpty()) {
            throw AssertionError(violationMessage(call, errors))
        }
    }

    // 왜: 계약에 없는 경로·메서드를 서버가 거절(401·403·404·405)하는 것은 계약대로이고, 받아들이면(2xx 등) 위반임
    private fun isRejectedUnknownRoute(message: ValidationReport.Message, status: Int): Boolean {
        return message.key in UNKNOWN_ROUTE_KEYS && status in REJECTED_STATUSES
    }

    private fun requestOf(call: Call, path: String, query: Map<String, List<String?>>): Request {
        val builder = SimpleRequest.Builder(call.request.method, path)
        query.forEach { (name, values) ->
            builder.withQueryParam(name, values.map { value -> decode(value.orEmpty()) })
        }
        call.request.headers.forEach { (name, value) -> builder.withHeader(name, value) }
        if (call.request.body != null) {
            builder.withContentType(JSON).withBody(call.request.body)
        }
        return builder.build()
    }

    private fun decode(value: String): String {
        return try {
            UriUtils.decode(value, StandardCharsets.UTF_8)
        } catch (exception: IllegalArgumentException) {
            value
        }
    }

    private fun violationMessage(call: Call, errors: List<ValidationReport.Message>): String {
        val details = errors.joinToString("\n") { message -> " - ${message.key}: ${message.message}" }
        val title = "API 계약 위반: ${call.request.method} ${call.request.uri} → ${call.response.status}"
        return "$title (docs/contracts/openapi/$service.yaml)\n$details\n응답 본문: ${call.response.body}"
    }

    private fun routesOf(context: ConfigurableApplicationContext): Set<Route> {
        val mapping = RequestMappingHandlerMapping()
        mapping.setApplicationContext(context)
        mapping.setEmbeddedValueResolver { value -> context.environment.resolvePlaceholders(value) }
        mapping.afterPropertiesSet()
        return mapping.handlerMethods.keys
            .flatMap { info ->
                val patterns = info.pathPatternsCondition?.patternValues.orEmpty().filterNot { pattern ->
                    isOutsideContract(
                        pattern,
                    )
                }
                val methods = info.methodsCondition.methods.map { method -> method.name }
                check(methods.isNotEmpty() || patterns.isEmpty()) { "HTTP 메서드를 정하지 않은 매핑은 계약과 대조할 수 없습니다: $info" }
                patterns.flatMap { pattern -> methods.map { method -> Route(method, pattern) } }
            }.toSet()
    }

    private fun isOutsideContract(pattern: String): Boolean {
        return pattern == ERROR_PATH || pattern.startsWith(DEV_PREFIX)
    }

    class Call(val request: CallRequest, val response: CallResponse)

    class CallRequest(
        val method: String,
        val uri: String,
        val headers: Map<String, String>,
        val body: String?,
    )

    class CallResponse(val status: Int, val contentType: String?, val body: String?)

    data class Route(val method: String, val path: String) {
        fun sameAs(other: Route): Boolean {
            return method == other.method && shape() == other.shape()
        }

        override fun toString(): String {
            return "$method $path"
        }

        private fun shape(): String {
            return path.replace(PATH_VARIABLE, "{}")
        }
    }

    companion object {
        private const val JSON = "application/json"
        private val UNKNOWN_ROUTE_KEYS =
            setOf("validation.request.path.missing", "validation.request.operation.notAllowed")
        private val REJECTED_STATUSES = setOf(401, 403, 404, 405)
        private const val CLIENT_ERROR_STATUS = 400
        private const val ERROR_PATH = "/error"
        private const val DEV_PREFIX = "/dev/"
        private val PATH_VARIABLE = Regex("\\{[^}]*}")
        private val HTTP_METHODS = setOf("get", "put", "post", "delete", "patch", "head", "options", "trace")
        private val contracts = ConcurrentHashMap<String, ApiContract>()

        fun of(service: String): ApiContract {
            return contracts.computeIfAbsent(service) { name -> ApiContract(name) }
        }

        private fun contractsDirectory(): File {
            return File(checkNotNull(System.getProperty("contracts.directory")) { "contracts.directory 시스템 속성이 없습니다" })
        }
    }
}
