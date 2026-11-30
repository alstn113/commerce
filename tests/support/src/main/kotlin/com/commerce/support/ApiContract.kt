package com.commerce.support

import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// 왜: docs/contracts/openapi/<서비스>.yaml이 원본이고, 서비스의 경로와 시험의 HTTP 호출이 이 계약과 같은지 확인함
class ApiContract private constructor(val service: String) {
    private val specification = File(contractsDirectory(), "openapi/$service.yaml")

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

    // 왜: 컨트롤러가 계약에 없는 경로를 열거나 계약의 경로를 구현하지 않으면 두 방향을 모두 알려 줌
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

    // 왜: 오류 페이지(/error)와 개발용 경로(/dev/**)는 계약에 적지 않음
    private fun isOutsideContract(pattern: String): Boolean {
        return pattern == ERROR_PATH || pattern.startsWith(DEV_PREFIX)
    }

    data class Route(val method: String, val path: String) {
        // 왜: 경로 변수의 이름과 정규식은 비교하지 않고 변수 자리만 비교함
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
