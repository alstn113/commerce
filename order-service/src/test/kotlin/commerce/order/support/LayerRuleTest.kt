package commerce.order.support

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import java.io.File

/**
 * 헥사고날 의존 방향을 소스에서 읽어 지킵니다(heymoa의 BoundaryRuleTest·ModuleBoundaryRuleTest 방식, ArchUnit 없이).
 * - 읽을 모듈은 settings.gradle.kts의 include에서 얻고, 계층마다 소스가 하나도 없으면 실패합니다(입력이 줄어든 채 통과하지 않게).
 * - 알려진 예외는 boundary/layer-allowlist.txt에만 두고, 이미 없어진 예외가 남아 있으면 실패합니다(목록은 줄이기만).
 */
class LayerRuleTest : DescribeSpec({
    val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    val modules = Regex("\"([a-z-]+)\"").findAll(File(root, "settings.gradle.kts").readText().substringAfter("include(")).map { it.groupValues[1] }.toList()

    data class Src(val module: String, val rel: String, val layer: String, val imports: List<String>, val text: String)

    val sources = modules.flatMap { m ->
        val base = File(root, "$m/src/main/kotlin")
        base.walkTopDown().filter { it.extension == "kt" }.map { f ->
            val text = f.readText()
            val pkg = Regex("^package ([\\w.]+)", RegexOption.MULTILINE).find(text)!!.groupValues[1]
            val layer = listOf("domain", "application", "presentation", "infra").firstOrNull { pkg.split('.').contains(it) } ?: "config"
            val rel = f.relativeTo(base).path.split('/').dropWhile { it != layer }.joinToString("/").ifEmpty { f.name }
            Src(m, rel, layer, Regex("^import ([\\w.]+)", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }.toList(), text)
        }.toList()
    }
    val allow = File(root, "order-service/src/test/resources/boundary/layer-allowlist.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.toSet()

    /** 계층별 금지 import(접두어). 같은 서비스의 다른 계층 패키지는 ".계층." 으로 막습니다. */
    fun forbidden(s: Src, imp: String): Boolean {
        val other = { layer: String -> imp.contains(".$layer.") && imp.startsWith("commerce.") }
        return when (s.layer) {
            "domain" -> !(imp.startsWith("java.") || imp.startsWith("kotlin.") || (imp.startsWith("commerce.") && imp.contains(".domain.")))
            "application" -> other("presentation") || other("infra") ||
                listOf("org.springframework.jdbc", "org.springframework.web", "org.springframework.http", "org.springframework.kafka",
                    "org.apache.kafka", "com.fasterxml.jackson").any { imp.startsWith(it) }
            "presentation" -> other("infra")
            "infra" -> other("presentation")
            else -> false
        }
    }

    val violations = sources.flatMap { s -> s.imports.filter { forbidden(s, it) }.map { "${s.module}/${s.rel} -> $it" } }

    describe("계층 의존 방향") {
        it("세 서비스 모두 계층마다 소스를 읽었다") {
            modules.size shouldBeGreaterThan 2
            modules.forEach { m ->
                listOf("domain", "application", "presentation", "infra").forEach { layer ->
                    check(sources.any { it.module == m && it.layer == layer }) { "$m 의 $layer 소스를 하나도 못 읽음" }
                }
            }
        }
        it("허용 목록 밖의 금지 import가 없다") { (violations.toSet() - allow).shouldBeEmpty() }
        it("허용 목록에 이미 고친 줄이 남아 있지 않다") { (allow - violations.toSet()).shouldBeEmpty() }
    }

    describe("유스케이스") {
        it("Service가 다른 Service를 주입받지 않는다(공유는 Handler로)") {
            sources.filter { it.layer == "application" }.flatMap { s ->
                Regex("@Service\\s+class (\\w+)\\(([^)]*)\\)", RegexOption.DOT_MATCHES_ALL).findAll(s.text).flatMap { m ->
                    Regex(":\\s*(\\w+Service)\\b").findAll(m.groupValues[2]).map { "${s.module}/${s.rel}: ${m.groupValues[1]} -> ${it.groupValues[1]}" }
                }
            }.shouldBeEmpty()
        }
        it("Service의 진입은 operator fun invoke 하나다") {
            sources.filter { it.layer == "application" }.flatMap { s ->
                Regex("@Service\\s+class (\\w+)\\(.*?\\n}\\n", RegexOption.DOT_MATCHES_ALL).findAll(s.text).mapNotNull { m ->
                    val publicFuns = Regex("\\n    (?:operator )?fun (\\w+)").findAll(m.value).map { it.groupValues[1] }.toList()
                    if (publicFuns == listOf("invoke")) null else "${s.module}/${s.rel}: ${m.groupValues[1]} $publicFuns"
                }
            }.shouldBeEmpty()
        }
    }
})
