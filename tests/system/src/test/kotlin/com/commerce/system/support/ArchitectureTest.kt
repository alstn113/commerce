package com.commerce.system.support

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.JavaMethodCall
import com.tngtech.archunit.core.domain.properties.CanBeAnnotated
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import com.tngtech.archunit.library.GeneralCodingRules
import com.tngtech.archunit.library.dependencies.SliceAssignment
import com.tngtech.archunit.library.dependencies.SliceIdentifier
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import com.tngtech.archunit.library.freeze.FreezingArchRule
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.util.concurrent.TimeUnit

class ArchitectureTest :
    DescribeSpec({
        val importedClasses = importProductionClasses()
        val moduleMainClasses = importModuleClasses(ImportOption.DoNotIncludeTests())
        val moduleTestClasses = importModuleClasses(ImportOption.OnlyIncludeTests())
        val moduleClasses = importModuleClasses()

        describe("서비스 경계") {
            it("Gradle에 등록된 모든 서비스가 경계 규칙에 있고 앱 클래스가 실제로 읽힌다") {
                val expectedServices = gradleServiceProjectPaths()
                    .filter { path -> ':' !in path }
                    .toSet()
                SERVICES.toSet() shouldBe expectedServices
                val applicationPackages = importedClasses
                    .filter { importedClass -> importedClass.isAnnotatedWith(SpringBootApplication::class.java) }
                    .map { importedClass -> importedClass.packageName }
                    .toSet()
                applicationPackages shouldBe
                    expectedServices.map { service -> "com.commerce.$service" }.toSet()
            }

            it("서비스마다 core·infra·app 모듈 셋을 가진다") {
                val projectPaths = gradleServiceProjectPaths()
                val expectedServices = projectPaths.filter { path -> ':' !in path }.toSet()
                val expectedModules = expectedServices.flatMap { service ->
                    listOf("$service/core", "$service/infra", "$service/app")
                }.toSet()
                (projectPaths - expectedServices).map { path -> path.replace(':', '/') }.toSet() shouldBe
                    expectedModules
                gradleModuleDirectories()
                    .filter { module -> module.startsWith("services/") && module != "services/gateway/app" }
                    .map { module -> module.removePrefix("services/") }
                    .toSet() shouldBe expectedModules
            }

            it("서비스마다 domain·application·infra·presentation 클래스를 읽는다") {
                SERVICES.forEach { service ->
                    listOf(DOMAIN_LAYER, APPLICATION_LAYER, INFRA_LAYER, PRESENTATION_LAYER).forEach { layer ->
                        importedClasses.any { importedClass ->
                            importedClass.packageName.startsWith("com.commerce.$service.") &&
                                layer in importedClass.packageName.split('.')
                        } shouldBe true
                    }
                }
            }

            it("tests/support는 서비스 코드를 쓰지 않는다") {
                checkRule(
                    rule = noClasses()
                        .that()
                        .resideInAPackage("com.commerce.support..")
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(
                            *(SERVICES + "gateway").map { service -> "com.commerce.$service.." }.toTypedArray(),
                        ),
                    importedClasses = moduleMainClasses,
                )
            }

            SERVICES.forEach { service ->
                it("$service 서비스는 다른 서비스의 코드를 쓰지 않는다") {
                    val otherServicePackages = SERVICES
                        .filter { otherService -> otherService != service }
                        .map { otherService -> "com.commerce.$otherService.." }
                        .toTypedArray()
                    checkRule(
                        rule = noClasses()
                            .that()
                            .resideInAPackage("com.commerce.$service..")
                            .should()
                            .dependOnClassesThat()
                            .resideInAnyPackage(*otherServicePackages),
                        importedClasses = importedClasses,
                    )
                }
            }
        }

        describe("계층") {
            it("domain·application·infra·presentation 의존 방향을 지킨다") {
                checkRule(
                    rule = FreezingArchRule.freeze(
                        layeredArchitecture()
                            .consideringOnlyDependenciesInLayers()
                            .layer(DOMAIN_LAYER)
                            .definedBy("com.commerce..domain..")
                            .layer(APPLICATION_LAYER)
                            .definedBy("com.commerce..application..")
                            .layer(INFRA_LAYER)
                            .definedBy("com.commerce..infra..")
                            .layer(PRESENTATION_LAYER)
                            .definedBy("com.commerce..presentation..")
                            .whereLayer(DOMAIN_LAYER)
                            .mayOnlyBeAccessedByLayers(APPLICATION_LAYER, INFRA_LAYER, PRESENTATION_LAYER)
                            .whereLayer(APPLICATION_LAYER)
                            .mayOnlyBeAccessedByLayers(INFRA_LAYER, PRESENTATION_LAYER)
                            .whereLayer(INFRA_LAYER)
                            .mayNotBeAccessedByAnyLayer()
                            .whereLayer(PRESENTATION_LAYER)
                            .mayNotBeAccessedByAnyLayer(),
                    ),
                    importedClasses = importedClasses,
                )
            }

            it("domain은 Kotlin·Java 표준과 domain만 쓴다") {
                checkRule(
                    rule = classes()
                        .that()
                        .resideInAPackage("com.commerce..domain..")
                        .should()
                        .onlyDependOnClassesThat()
                        .resideInAnyPackage("com.commerce..domain..", *STANDARD_PACKAGES),
                    importedClasses = importedClasses,
                )
            }

            it("application은 domain·application과 Spring stereotype·transaction·dao, Resilience4j Bulkhead, SLF4J만 쓴다") {
                checkRule(
                    rule = classes()
                        .that()
                        .resideInAPackage("com.commerce..application..")
                        .should()
                        .onlyDependOnClassesThat()
                        .resideInAnyPackage(
                            "com.commerce..domain..",
                            "com.commerce..application..",
                            "org.springframework.stereotype..",
                            "org.springframework.transaction..",
                            "org.springframework.dao..",
                            "io.github.resilience4j.bulkhead..",
                            "org.slf4j..",
                            *STANDARD_PACKAGES,
                        ),
                    importedClasses = importedClasses,
                )
            }

            it("계층은 정해진 모듈에 산다(core = domain·application, infra = infra, app = presentation·조립)") {
                checkRule(
                    rule = classes()
                        .that(IN_SERVICE_MODULE)
                        .should(liveInModuleOfTheirLayer()),
                    importedClasses = moduleMainClasses,
                )
            }

            it("서비스 안 도메인 사이에 domain·application 순환 의존이 늘지 않는다") {
                checkRule(
                    rule = FreezingArchRule.freeze(
                        slices()
                            .assignedFrom(CoreDomainSlices)
                            .should()
                            .beFreeOfCycles(),
                    ),
                    importedClasses = importedClasses,
                )
            }
        }

        describe("유스케이스") {
            val springComponent = CanBeAnnotated.Predicates
                .annotatedWith(Service::class.java)
                .or(CanBeAnnotated.Predicates.annotatedWith(Component::class.java))

            it("Service·Handler가 Service를 주입받지 않는다(공유는 Handler로)") {
                checkRule(
                    rule = classes()
                        .that()
                        .resideInAPackage("com.commerce..application..")
                        .and(springComponent)
                        .should(notInjectOtherService()),
                    importedClasses = importedClasses,
                )
            }

            it("Service의 공개 진입은 invoke 하나다") {
                checkRule(
                    rule = classes()
                        .that()
                        .resideInAPackage("com.commerce..application..")
                        .and()
                        .areAnnotatedWith(Service::class.java)
                        .should(haveInvokeAsOnlyPublicMethod()),
                    importedClasses = importedClasses,
                )
            }
        }

        describe("서비스 안 도메인 방향") {
            SERVICES_WITH_COMMON.forEach { service ->
                it("${service}의 common domain·application은 다른 도메인을 쓰지 않는다") {
                    checkRule(
                        rule = noClasses()
                            .that()
                            .resideInAnyPackage(
                                "com.commerce.$service.common.domain..",
                                "com.commerce.$service.common.application..",
                            )
                            .should()
                            .dependOnClassesThat(
                                JavaClass.Predicates
                                    .resideInAPackage("com.commerce.$service..")
                                    .and(
                                        DescribedPredicate.not(
                                            JavaClass.Predicates.resideInAPackage(
                                                "com.commerce.$service.common..",
                                            ),
                                        ),
                                    ),
                            ),
                        importedClasses = importedClasses,
                    )
                }
            }

            ORDER_DOMAIN_DIRECTION.forEachIndexed { index, lowerDomain ->
                val upperDomains = ORDER_DOMAIN_DIRECTION.take(index)
                if (upperDomains.isEmpty()) {
                    return@forEachIndexed
                }
                it("order의 $lowerDomain domain·application은 위 도메인 ${upperDomains.joinToString()}을 쓰지 않는다") {
                    checkRule(
                        rule = noClasses()
                            .that()
                            .resideInAnyPackage(
                                "com.commerce.order.$lowerDomain.domain..",
                                "com.commerce.order.$lowerDomain.application..",
                            )
                            .should()
                            .dependOnClassesThat()
                            .resideInAnyPackage(
                                *upperDomains
                                    .map { upperDomain -> "com.commerce.order.$upperDomain.." }
                                    .toTypedArray(),
                            ),
                        importedClasses = importedClasses,
                    )
                }
            }
        }

        describe("배치") {
            it("application 아래에 port 패키지를 두지 않고 인터페이스는 application에 바로 둔다") {
                checkRule(
                    rule = noClasses()
                        .should()
                        .resideInAPackage("com.commerce..application.port.."),
                    importedClasses = importedClasses,
                )
            }

            it("인터페이스 이름은 Port로 끝나지 않고 역할을 말한다") {
                checkRule(
                    rule = noClasses()
                        .that()
                        .areInterfaces()
                        .should()
                        .haveSimpleNameEndingWith("Port"),
                    importedClasses = importedClasses,
                )
            }

            it("Service는 인터페이스 없이 구체 클래스다") {
                checkRule(
                    rule = noClasses()
                        .that()
                        .resideInAPackage("com.commerce..application")
                        .and()
                        .haveSimpleNameEndingWith("Service")
                        .should()
                        .beInterfaces()
                        .orShould()
                        .implement(JavaClass.Predicates.resideInAPackage("com.commerce..")),
                    importedClasses = importedClasses,
                )
            }

            it("JPA 엔티티는 infra/persistence/entity에 둔다") {
                checkRule(
                    rule = classes()
                        .that()
                        .areAnnotatedWith("jakarta.persistence.Entity")
                        .should()
                        .resideInAPackage("com.commerce..infra.persistence.entity.."),
                    importedClasses = importedClasses,
                )
            }

            it("Controller는 presentation/api에 둔다") {
                checkRule(
                    rule = classes()
                        .that()
                        .areAnnotatedWith(RestController::class.java)
                        .should()
                        .resideInAPackage("com.commerce..presentation.api.."),
                    importedClasses = importedClasses,
                )
            }

            it("스케줄 진입점은 presentation/scheduler에 둔다") {
                checkRule(
                    rule = methods()
                        .that()
                        .areAnnotatedWith(Scheduled::class.java)
                        .should()
                        .beDeclaredInClassesThat()
                        .resideInAPackage("com.commerce..presentation.scheduler.."),
                    importedClasses = importedClasses,
                )
            }

            it("Kafka 소비자는 presentation/consumer에 둔다") {
                checkRule(
                    rule = methods()
                        .that()
                        .areAnnotatedWith(KafkaListener::class.java)
                        .should()
                        .beDeclaredInClassesThat()
                        .resideInAPackage("com.commerce..presentation.consumer.."),
                    importedClasses = importedClasses,
                )
            }
        }

        describe("역할") {
            ROLE_SERVICES.forEach { service ->
                it("${service}의 스케줄러와 Kafka 소비자는 WorkerOnly를 단다") {
                    checkRule(
                        rule = classes()
                            .that()
                            .resideInAnyPackage(
                                "com.commerce.$service..presentation.scheduler..",
                                "com.commerce.$service..presentation.consumer..",
                            )
                            .and()
                            .areTopLevelClasses()
                            .and()
                            .resideOutsideOfPackage("..dto..")
                            .should()
                            .beAnnotatedWith("com.commerce.$service.config.WorkerOnly"),
                        importedClasses = importedClasses,
                    )
                }

                it("${service}의 ApiOnly·WorkerOnly 클래스는 @Profile을 겹쳐 달지 않는다(하나만 맞아도 떠서 역할 제한이 풀림)") {
                    checkRule(
                        rule = noClasses()
                            .that()
                            .areAnnotatedWith("com.commerce.$service.config.ApiOnly")
                            .or()
                            .areAnnotatedWith("com.commerce.$service.config.WorkerOnly")
                            .should()
                            .beAnnotatedWith(Profile::class.java),
                        importedClasses = importedClasses,
                    )
                }

                it("${service}의 Controller는 ApiOnly를 단다") {
                    checkRule(
                        rule = classes()
                            .that()
                            .resideInAPackage("com.commerce.$service..")
                            .and()
                            .areAnnotatedWith(RestController::class.java)
                            .and()
                            // 왜: DevController는 local·test와 역할을 @Profile 한 식으로 적음(DevControllerProfileTest)
                            .doNotHaveSimpleName("DevController")
                            .should()
                            .beAnnotatedWith("com.commerce.$service.config.ApiOnly"),
                        importedClasses = importedClasses,
                    )
                }
            }
        }

        describe("설정 이름") {
            it("@Configuration 클래스는 Config로 끝난다") {
                checkRule(
                    rule = classes()
                        .that()
                        .areAnnotatedWith(Configuration::class.java)
                        .should()
                        .haveSimpleNameEndingWith("Config"),
                    importedClasses = importedClasses,
                )
            }

            it("@ConfigurationProperties 클래스는 Properties로 끝난다") {
                checkRule(
                    rule = classes()
                        .that()
                        .areAnnotatedWith(
                            ConfigurationProperties::class.java,
                        )
                        .should()
                        .haveSimpleNameEndingWith("Properties"),
                    importedClasses = importedClasses,
                )
            }
        }
        describe("시계와 대기") {
            it("main 코드는 현재 시각을 직접 읽지 않고 주입한 Clock을 쓴다") {
                checkRule(
                    rule = noClasses()
                        .should()
                        .callMethodWhere(CURRENT_TIME_CALL)
                        .`as`(
                            "main 코드는 Instant.now() 같은 직접 호출 대신 주입한 Clock으로 시각을 읽고 " +
                                "Clock.systemUTC()는 @Bean 메서드에서만 불러 주세요",
                        ),
                    importedClasses = importedClasses,
                )
            }

            it("테스트는 공용 대기 함수 밖에서 Thread.sleep으로 고정 시간을 기다리지 않는다") {
                checkRule(
                    rule = classes()
                        .should(NOT_SLEEP_OUTSIDE_POLLING_HELPERS)
                        .`as`("테스트는 Thread.sleep 대신 eventually 같은 공용 대기 함수(POLLING_HELPERS)로 조건을 기다려 주세요"),
                    importedClasses = moduleTestClasses,
                )
            }
        }

        describe("주입과 불변") {
            it("main 코드는 필드 주입 대신 생성자로 의존성을 받는다") {
                checkRule(
                    rule = GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION
                        .`as`("main 코드는 @Autowired·@Value 필드 주입 대신 생성자 주입을 써 주세요"),
                    importedClasses = importedClasses,
                )
            }

            it("domain 클래스의 필드는 모두 val(final)이다") {
                checkRule(
                    rule = fields()
                        .that()
                        .areDeclaredInClassesThat()
                        .resideInAPackage("com.commerce..domain..")
                        .and()
                        .areNotStatic()
                        .should()
                        .beFinal()
                        .`as`("domain 클래스의 필드는 var·lateinit 대신 val로 선언해 주세요"),
                    importedClasses = importedClasses,
                )
            }
        }

        describe("이름과 파일") {
            it("주입받는 의존성의 이름은 타입 이름 그대로다") {
                checkRule(
                    rule = fields().should(beNamedAfterTheirType()),
                    importedClasses = moduleClasses,
                )
            }

            it("금지한 접미어로 최상위 타입 이름을 짓지 않는다") {
                checkRule(
                    rule = classes().that().areTopLevelClasses().should(notHaveForbiddenTypeNameSuffix()),
                    importedClasses = moduleClasses,
                )
            }

            it("파일 하나에 최상위 타입은 하나이고 파일 이름과 같다") {
                checkRule(
                    rule = classes().that(KOTLIN_TYPE).should(beOnlyTypeInFileNamedAfterIt()),
                    importedClasses = moduleClasses,
                )
            }
        }

        describe("영속성") {
            it("@Modifying에 flushAutomatically·clearAutomatically를 쓰지 않는다") {
                checkRule(
                    rule = methods().should(notFlushOrClearAutomatically()),
                    importedClasses = moduleMainClasses,
                )
            }
        }
    })

private val SERVICES = listOf("order", "coupon", "notification", "user", "catalog", "display")

private val SERVICES_WITH_COMMON = listOf("order", "coupon", "catalog", "display")

private val ROLE_SERVICES = listOf("order", "coupon", "catalog")

private val ORDER_DOMAIN_DIRECTION = listOf("reconciliation", "cancel", "payment", "ordering", "outbox")

private val POLLING_HELPERS = emptyMap<String, Set<String>>()

private val CURRENT_TIME_CALL =
    DescribedPredicate.describe<JavaMethodCall>("현재 시각 직접 호출") { call ->
        val isClocklessNow =
            call.target.name == "now" &&
                call.targetOwner.packageName == "java.time" &&
                call.target.rawParameterTypes.none { parameterType -> parameterType.isEquivalentTo(Clock::class.java) }
        val isCurrentTimeMillis =
            call.targetOwner.isEquivalentTo(System::class.java) && call.target.name == "currentTimeMillis"
        val isSystemClockOutsideBean =
            call.targetOwner.isEquivalentTo(Clock::class.java) &&
                call.target.name.startsWith("system") &&
                !call.origin.isAnnotatedWith(Bean::class.java)
        isClocklessNow || isCurrentTimeMillis || isSystemClockOutsideBean
    }

private val FIXED_SLEEP_CALL =
    DescribedPredicate.describe<JavaMethodCall>("고정 시간 대기 호출") { call ->
        call.target.name == "sleep" &&
            (
                call.targetOwner.isEquivalentTo(Thread::class.java) ||
                    call.targetOwner.isEquivalentTo(TimeUnit::class.java)
                )
    }

private val NOT_SLEEP_OUTSIDE_POLLING_HELPERS =
    object : ArchCondition<JavaClass>("공용 대기 함수 밖에서 고정 시간 대기를 부르지 않는다") {
        override fun check(javaClass: JavaClass, events: ConditionEvents) {
            javaClass.methodCallsFromSelf
                .filter { call -> FIXED_SLEEP_CALL.test(call) && !isPollingHelper(call) }
                .forEach { call -> events.add(SimpleConditionEvent.violated(call, call.description)) }
        }
    }

private fun isPollingHelper(call: JavaMethodCall): Boolean {
    return call.origin.name in POLLING_HELPERS[call.originOwner.name].orEmpty()
}

private const val DOMAIN_LAYER = "domain"
private const val APPLICATION_LAYER = "application"
private const val INFRA_LAYER = "infra"
private const val PRESENTATION_LAYER = "presentation"

// 왜: 컴파일러가 Kotlin 표준 라이브러리와 null 표기(org.jetbrains.annotations)를 바이트코드에 직접 남김
private val STANDARD_PACKAGES = arrayOf("java..", "kotlin..", "org.jetbrains.annotations..")

private fun importProductionClasses(): JavaClasses {
    return ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(SERVICES.map { service -> "com.commerce.$service" })
}

private fun importModuleClasses(vararg importOptions: ImportOption): JavaClasses {
    return ClassFileImporter()
        .withImportOptions(importOptions.toList())
        .importPaths(gradleModuleClassDirectories())
}

private fun checkRule(rule: ArchRule, importedClasses: JavaClasses) {
    rule.check(importedClasses)
}
