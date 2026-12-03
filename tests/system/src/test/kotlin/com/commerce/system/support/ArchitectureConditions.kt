package com.commerce.system.support

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaField
import com.tngtech.archunit.core.domain.JavaMethod
import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent

private const val KOTLIN_METADATA = "kotlin.Metadata"

private const val KOTLIN_CLASS_KIND = 1

private const val AUTOWIRED = "org.springframework.beans.factory.annotation.Autowired"

private const val MODIFYING = "org.springframework.data.jpa.repository.Modifying"

private val MODULE_PATH_PATTERN = Regex("/services/\\w+/(core|infra|api|worker|boot)/build/")

// 왜: 계층 이름이 패키지에 여럿 있으면 이 순서로 먼저 나온 것이 그 클래스의 계층
private val LAYER_PRIORITY = listOf("domain", "application", "presentation", "infra")

private val DEPENDENCY_TYPE_SUFFIXES =
    listOf(
        "Service",
        "Repository",
        "Handler",
        "Gateway",
        "Publisher",
        "Adapter",
        "Policy",
        "Sender",
        "Lock",
        "Issuer",
        "Hasher",
        "Signer",
        "Releaser",
        "Reader",
        "Store",
        "Scanner",
        "Searcher",
        "Confirmer",
        "Assembler",
        "Control",
        "Queue",
        "Index",
        "Gate",
    )

private val FORBIDDEN_TYPE_SUFFIXES =
    listOf(
        "Dto",
        "Info",
        "Vo",
        "View",
        "Summary",
        "Row",
        "Props",
        "Configuration",
        "Req",
        "Res",
        "Util",
        "Utils",
        "ReplyBody",
    )

internal val IN_SERVICE_MODULE: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("services/<서비스>/core·infra·api·worker·boot 모듈에 있는") { javaClass ->
        moduleKindOf(javaClass) != null
    }

internal val KOTLIN_TYPE: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("코틀린 최상위 타입(파일 파사드·합성 클래스 제외)인") { javaClass ->
        javaClass.isTopLevelClass &&
            javaClass.source
                .flatMap { source -> source.fileName }
                .map { name -> name.endsWith(".kt") }
                .orElse(false) &&
            javaClass
                .tryGetAnnotationOfType(KOTLIN_METADATA)
                .map { metadata ->
                    metadata
                        .tryGetExplicitlyDeclaredProperty("k")
                        .map { kind ->
                            kind == KOTLIN_CLASS_KIND
                        }.orElse(true)
                }.orElse(false)
    }

private fun moduleKindOf(javaClass: JavaClass): String? {
    val uri = javaClass.source.map { source -> source.uri.toString() }.orElse(null) ?: return null
    return MODULE_PATH_PATTERN.find(uri)?.groupValues?.get(1)
}

private fun layerOf(javaClass: JavaClass): String {
    val segments = javaClass.packageName.split('.')
    return LAYER_PRIORITY.firstOrNull { layer -> layer in segments } ?: "config"
}

internal fun liveInModuleOfTheirLayer(): ArchCondition<JavaClass> {
    return object : ArchCondition<JavaClass>(
        "계층에 맞는 모듈에 산다(core = domain·application, infra = infra, api = presentation.api, worker = 그 밖의 presentation, boot = 나머지)",
    ) {
        override fun check(javaClass: JavaClass, events: ConditionEvents) {
            val moduleKind = moduleKindOf(javaClass) ?: return
            val layer = layerOf(javaClass)
            val expectedModuleKind =
                when (layer) {
                    "domain", "application" -> "core"
                    "infra" -> "infra"
                    "presentation" -> presentationModuleOf(javaClass)
                    else -> "boot"
                }
            if (moduleKind != expectedModuleKind) {
                events.add(
                    SimpleConditionEvent.violated(
                        javaClass,
                        "${javaClass.name}는 $layer 계층인데 $moduleKind 모듈에 있음${javaClass.sourceCodeLocation}",
                    ),
                )
            }
        }
    }
}

internal fun notInjectOtherService(): ArchCondition<JavaClass> {
    return object : ArchCondition<JavaClass>("다른 Service를 생성자로 주입받지 않는다") {
        override fun check(javaClass: JavaClass, events: ConditionEvents) {
            javaClass.constructors
                .flatMap { constructor -> constructor.rawParameterTypes }
                .filter { parameterType -> parameterType.simpleName.endsWith("Service") }
                .distinct()
                .forEach { parameterType ->
                    events.add(
                        SimpleConditionEvent.violated(
                            javaClass,
                            "${javaClass.simpleName}가 ${parameterType.simpleName}을 주입받음${javaClass.sourceCodeLocation}",
                        ),
                    )
                }
        }
    }
}

internal fun haveInvokeAsOnlyPublicMethod(): ArchCondition<JavaClass> {
    return object : ArchCondition<JavaClass>("공개 메서드가 invoke 하나뿐이다") {
        override fun check(javaClass: JavaClass, events: ConditionEvents) {
            val publicMethodNames = javaClass.methods
                .filter { method -> isPublicEntry(method) }
                .map { method -> method.name }
            if (publicMethodNames != listOf("invoke")) {
                events.add(
                    SimpleConditionEvent.violated(
                        javaClass,
                        "${javaClass.simpleName}의 공개 메서드는 $publicMethodNames${javaClass.sourceCodeLocation}",
                    ),
                )
            }
        }
    }
}

private fun isPublicEntry(method: JavaMethod): Boolean {
    return JavaModifier.PUBLIC in method.modifiers &&
        JavaModifier.STATIC !in method.modifiers &&
        JavaModifier.SYNTHETIC !in method.modifiers &&
        JavaModifier.BRIDGE !in method.modifiers
}

internal fun beNamedAfterTheirType(): ArchCondition<JavaField> {
    return object : ArchCondition<JavaField>("주입받는 의존성의 이름이 타입 이름 그대로(camelCase)다") {
        override fun check(field: JavaField, events: ConditionEvents) {
            val typeName = field.rawType.simpleName
            val isCompilerGenerated = '$' in field.name
            if (isCompilerGenerated ||
                DEPENDENCY_TYPE_SUFFIXES.none { suffix -> typeName.endsWith(suffix) } ||
                !isInjected(field)
            ) {
                return
            }
            val expectedName = typeName.replaceFirstChar { character -> character.lowercaseChar() }
            if (field.name != expectedName) {
                events.add(
                    SimpleConditionEvent.violated(
                        field,
                        "${field.fullName}의 이름은 $expectedName 이어야 함${field.sourceCodeLocation}",
                    ),
                )
            }
        }
    }
}

private fun isInjected(field: JavaField): Boolean {
    val isConstructorInjected = field.owner.constructors.any { constructor ->
        field.rawType in
            constructor.rawParameterTypes
    }
    return isConstructorInjected || field.isAnnotatedWith(AUTOWIRED)
}

internal fun notHaveForbiddenTypeNameSuffix(): ArchCondition<JavaClass> {
    return object : ArchCondition<JavaClass>("금지한 접미어(${FORBIDDEN_TYPE_SUFFIXES.joinToString()})로 끝나지 않는다") {
        override fun check(javaClass: JavaClass, events: ConditionEvents) {
            val suffix = FORBIDDEN_TYPE_SUFFIXES.firstOrNull { forbidden ->
                javaClass.simpleName.endsWith(forbidden) && javaClass.simpleName != forbidden
            } ?: return
            events.add(
                SimpleConditionEvent.violated(
                    javaClass,
                    "${javaClass.name}는 금지한 접미어 $suffix 로 끝남${javaClass.sourceCodeLocation}",
                ),
            )
        }
    }
}

internal fun beOnlyTypeInFileNamedAfterIt(): ArchCondition<JavaClass> {
    return object : ArchCondition<JavaClass>("파일의 유일한 최상위 타입이고 파일 이름과 이름이 같다") {
        private var typeCountByFile = emptyMap<String, Int>()

        override fun init(allObjectsToTest: Collection<JavaClass>) {
            typeCountByFile = allObjectsToTest.groupingBy { javaClass -> fileKeyOf(javaClass) }.eachCount()
        }

        override fun check(javaClass: JavaClass, events: ConditionEvents) {
            val fileName = javaClass.source
                .flatMap { source -> source.fileName }
                .get()
                .removeSuffix(".kt")
            val typeCount = typeCountByFile.getValue(fileKeyOf(javaClass))
            val problem =
                when {
                    typeCount > 1 -> "파일에 최상위 타입이 ${typeCount}개"
                    javaClass.simpleName != fileName -> "타입 이름이 파일 이름과 다름"
                    else -> return
                }
            events.add(
                SimpleConditionEvent.violated(
                    javaClass,
                    "${javaClass.name}($fileName.kt): $problem${javaClass.sourceCodeLocation}",
                ),
            )
        }
    }
}

private fun fileKeyOf(javaClass: JavaClass): String {
    return "${javaClass.packageName}/${javaClass.source.flatMap { source -> source.fileName }.get()}"
}

internal fun notFlushOrClearAutomatically(): ArchCondition<JavaMethod> {
    return object : ArchCondition<JavaMethod>("@Modifying에 flushAutomatically·clearAutomatically를 쓰지 않는다") {
        override fun check(method: JavaMethod, events: ConditionEvents) {
            val modifying = method.tryGetAnnotationOfType(MODIFYING).orElse(null) ?: return
            listOf("flushAutomatically", "clearAutomatically")
                .filter { property -> modifying.tryGetExplicitlyDeclaredProperty(property).isPresent }
                .forEach { property ->
                    events.add(
                        SimpleConditionEvent.violated(method, "${method.fullName}의 @Modifying이 $property 를 지정함"),
                    )
                }
        }
    }
}

private fun presentationModuleOf(javaClass: JavaClass): String {
    return if (".presentation.api" in javaClass.packageName) "api" else "worker"
}
