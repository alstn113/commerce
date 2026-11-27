package commerce.system.support

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import java.io.File

/**
 * 헥사고날 의존 방향을 소스에서 읽어 지킵니다(heymoa의 BoundaryRuleTest·ModuleBoundaryRuleTest 방식, ArchUnit 없이).
 * - 읽을 모듈은 settings.gradle.kts의 include에서 얻고, 계층마다 소스가 하나도 없으면 실패합니다(입력이 줄어든 채 통과하지 않게).
 * - 알려진 예외는 boundary/layer-allowlist.txt에만 두고, 이미 없어진 예외가 남아 있으면 실패합니다(목록은 줄이기만).
 */
private val LAYERS = listOf("domain", "application", "presentation", "infra")

class LayerRuleTest : DescribeSpec({
    val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    val modules = Regex("includeWithFlags\\(\":([a-z:-]+)\"").findAll(File(root, "settings.gradle.kts").readText()).map { it.groupValues[1].replace(':', '/') }.toList()

    data class Src(val module: String, val rel: String, val layer: String, val imports: List<String>, val text: String)

    val sources = modules.flatMap { m ->
        val base = File(root, "$m/src/main/kotlin")
        base.walkTopDown().filter { it.extension == "kt" }.map { f ->
            val text = f.readText()
            val pkg = Regex("^package ([\\w.]+)", RegexOption.MULTILINE).find(text)!!.groupValues[1]
            val layer = LAYERS.firstOrNull { pkg.split('.').contains(it) } ?: "config"
            // commerce/<서비스>/ 아래 경로: 도메인 폴더가 있으면 남겨 같은 이름의 파일을 가립니다.
            val rel = f.relativeTo(base).path.split('/').drop(2).joinToString("/")
            Src(m, rel, layer, Regex("^import ([\\w.]+)", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }.toList(), text)
        }.toList()
    }
    val allow = File(root, "system-test/src/test/resources/boundary/layer-allowlist.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.toSet()

    /** 서비스 이름(commerce.<svc>.…) */
    fun svc(s: Src) = Regex("^package commerce\\.(\\w+)", RegexOption.MULTILINE).find(s.text)!!.groupValues[1]

    /**
     * domain·application은 허용 목록(이것만 됨), presentation·infra는 금지 목록(이것만 안 됨). 문서 59 §10.
     * application의 Spring은 공급자 중립 추상화(stereotype·transaction·dao)만.
     */
    fun forbidden(s: Src, ref: String): Boolean {
        val own = "commerce.${svc(s)}."
        val std = ref.startsWith("java.") || ref.startsWith("kotlin.")
        // 같은 서비스 안 참조의 계층: commerce.<서비스>.[<도메인>.]<계층>.…
        val to = if (ref.startsWith(own)) ref.removePrefix(own).split('.').firstOrNull { it in LAYERS } else null
        return when (s.layer) {
            "domain" -> !(std || to == "domain")
            "application" -> !(std || to == "domain" || to == "application" ||
                listOf("org.springframework.stereotype.", "org.springframework.transaction.", "org.springframework.dao.", "org.slf4j.").any { ref.startsWith(it) })
            "presentation" -> to == "infra"
            "infra" -> to == "presentation"
            else -> false
        }
    }

    /** import 줄 + 본문에 패키지 이름을 통째로 쓴 참조(예: @org.springframework.web.bind…) */
    fun refs(s: Src): List<String> {
        val body = s.text.lines().filterNot { it.startsWith("import ") || it.startsWith("package ") || it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")
        val fqn = Regex("\\b((?:org|com|io|commerce)\\.[a-z][\\w]*(?:\\.[a-z][\\w]*)+\\.[A-Z]\\w*)").findAll(body).map { it.groupValues[1] }
        return s.imports + fqn
    }

    val violations = sources.flatMap { s -> refs(s).filter { forbidden(s, it) }.distinct().map { "${s.module}/${s.rel} -> $it" } }

    describe("계층 의존 방향") {
        it("세 서비스 모두 계층마다 소스를 읽었다") {
            modules.size shouldBeGreaterThan 9
            listOf("order", "coupon", "notification").forEach { svc ->
                listOf("domain", "application", "presentation", "infra").forEach { layer ->
                    check(sources.any { svc(it) == svc && it.layer == layer }) { "$svc 의 $layer 소스를 하나도 못 읽음" }
                }
            }
        }

        it("계층이 정해진 모듈에 산다(core = domain·application, infra = infra, app = presentation·조립)") {
            sources.filter { s ->
                val kind = s.module.substringAfterLast('/')
                when (s.layer) { "domain", "application" -> kind != "core"; "infra" -> kind != "infra"; else -> kind != "app" }
            }.map { "${it.module}/${it.rel} (${it.layer})" }.shouldBeEmpty()
        }
        it("허용 목록 밖의 금지 import가 없다") { (violations.toSet() - allow).shouldBeEmpty() }
        it("허용 목록에 이미 고친 줄이 남아 있지 않다") { (allow - violations.toSet()).shouldBeEmpty() }
    }

    describe("유스케이스") {
        it("Service·Handler가 Service를 주입받지 않는다(공유는 Handler로)") {
            sources.filter { it.layer == "application" }.flatMap { s ->
                // 생성자는 ") {"에서 끝납니다(@Value("…")의 괄호에서 끊기지 않게).
                Regex("@(?:Service|Component)\\s+class (\\w+)\\((.*?)\\)\\s*\\{", RegexOption.DOT_MATCHES_ALL).findAll(s.text).flatMap { m ->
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
