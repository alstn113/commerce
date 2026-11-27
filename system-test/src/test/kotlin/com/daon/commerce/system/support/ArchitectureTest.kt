package com.daon.commerce.system.support

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import com.tngtech.archunit.library.dependencies.SliceAssignment
import com.tngtech.archunit.library.dependencies.SliceIdentifier
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import com.tngtech.archunit.library.freeze.FreezingArchRule
import io.kotest.core.spec.style.DescribeSpec

class ArchitectureTest :
    DescribeSpec({
        val importedClasses = importProductionClasses()

        describe("서비스 경계") {
            SERVICES.forEach { service ->
                it("$service 서비스는 다른 서비스의 코드를 쓰지 않는다") {
                    val otherServicePackages = SERVICES
                        .filter { otherService -> otherService != service }
                        .map { otherService -> "com.daon.commerce.$otherService.." }
                        .toTypedArray()
                    checkRule(
                        rule = noClasses()
                            .that()
                            .resideInAPackage("com.daon.commerce.$service..")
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
                            .definedBy("com.daon.commerce..domain..")
                            .layer(APPLICATION_LAYER)
                            .definedBy("com.daon.commerce..application..")
                            .layer(INFRA_LAYER)
                            .definedBy("com.daon.commerce..infra..")
                            .layer(PRESENTATION_LAYER)
                            .definedBy("com.daon.commerce..presentation..")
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

            it("domain은 Spring·JPA·Jackson·Kafka·Redis를 모른다") {
                checkRule(
                    rule = noClasses()
                        .that()
                        .resideInAPackage("com.daon.commerce..domain..")
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(*FRAMEWORK_PACKAGES, "org.springframework.."),
                    importedClasses = importedClasses,
                )
            }

            it("application은 JPA·웹·Jackson·Kafka·Redis를 모른다") {
                checkRule(
                    rule = noClasses()
                        .that()
                        .resideInAPackage("com.daon.commerce..application..")
                        .should()
                        .dependOnClassesThat()
                        .resideInAnyPackage(
                            *FRAMEWORK_PACKAGES,
                            "org.springframework.web..",
                            "org.springframework.data..",
                        ),
                    importedClasses = importedClasses,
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

        describe("서비스 안 도메인 방향") {
            SERVICES_WITH_COMMON.forEach { service ->
                it("${service}의 common domain·application은 다른 도메인을 쓰지 않는다") {
                    checkRule(
                        rule = noClasses()
                            .that()
                            .resideInAnyPackage(
                                "com.daon.commerce.$service.common.domain..",
                                "com.daon.commerce.$service.common.application..",
                            )
                            .should()
                            .dependOnClassesThat(
                                JavaClass.Predicates
                                    .resideInAPackage("com.daon.commerce.$service..")
                                    .and(
                                        DescribedPredicate.not(
                                            JavaClass.Predicates.resideInAPackage(
                                                "com.daon.commerce.$service.common..",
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
                                "com.daon.commerce.order.$lowerDomain.domain..",
                                "com.daon.commerce.order.$lowerDomain.application..",
                            )
                            .should()
                            .dependOnClassesThat()
                            .resideInAnyPackage(
                                *upperDomains
                                    .map { upperDomain -> "com.daon.commerce.order.$upperDomain.." }
                                    .toTypedArray(),
                            ),
                        importedClasses = importedClasses,
                    )
                }
            }
        }

        describe("배치") {
            it("application/port에는 인터페이스만 둔다") {
                checkRule(
                    rule = classes()
                        .that()
                        .resideInAPackage("com.daon.commerce..application.port..")
                        .and()
                        .areTopLevelClasses()
                        .should()
                        .beInterfaces(),
                    importedClasses = importedClasses,
                )
            }

            it("application/port 인터페이스는 Repository나 Port로 끝난다") {
                checkRule(
                    rule = classes()
                        .that()
                        .resideInAPackage("com.daon.commerce..application.port..")
                        .and()
                        .areTopLevelClasses()
                        .should()
                        .haveSimpleNameEndingWith("Repository")
                        .orShould()
                        .haveSimpleNameEndingWith("Port"),
                    importedClasses = importedClasses,
                )
            }

            it("Service는 들어오는 포트 없이 구체 클래스다") {
                checkRule(
                    rule = noClasses()
                        .that()
                        .resideInAPackage("com.daon.commerce..application")
                        .and()
                        .haveSimpleNameEndingWith("Service")
                        .should()
                        .beInterfaces()
                        .orShould()
                        .implement(JavaClass.Predicates.resideInAPackage("com.daon.commerce..")),
                    importedClasses = importedClasses,
                )
            }

            it("JPA 엔티티는 infra/persistence/entity에 둔다") {
                checkRule(
                    rule = classes()
                        .that()
                        .areAnnotatedWith("jakarta.persistence.Entity")
                        .should()
                        .resideInAPackage("com.daon.commerce..infra.persistence.entity.."),
                    importedClasses = importedClasses,
                )
            }

            it("Controller는 presentation/api에 둔다") {
                checkRule(
                    rule = classes()
                        .that()
                        .areAnnotatedWith(org.springframework.web.bind.annotation.RestController::class.java)
                        .should()
                        .resideInAPackage("com.daon.commerce..presentation.api.."),
                    importedClasses = importedClasses,
                )
            }

            it("스케줄 진입점은 presentation/scheduler에 둔다") {
                checkRule(
                    rule = methods()
                        .that()
                        .areAnnotatedWith(org.springframework.scheduling.annotation.Scheduled::class.java)
                        .should()
                        .beDeclaredInClassesThat()
                        .resideInAPackage("com.daon.commerce..presentation.scheduler.."),
                    importedClasses = importedClasses,
                )
            }

            it("Kafka 소비자는 presentation/consumer에 둔다") {
                checkRule(
                    rule = methods()
                        .that()
                        .areAnnotatedWith(org.springframework.kafka.annotation.KafkaListener::class.java)
                        .should()
                        .beDeclaredInClassesThat()
                        .resideInAPackage("com.daon.commerce..presentation.consumer.."),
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
                                "com.daon.commerce.$service..presentation.scheduler..",
                                "com.daon.commerce.$service..presentation.consumer..",
                            )
                            .and()
                            .areTopLevelClasses()
                            .and()
                            .resideOutsideOfPackage("..dto..")
                            .should()
                            .beAnnotatedWith("com.daon.commerce.$service.config.WorkerOnly")
                            .allowEmptyShould(true),
                        importedClasses = importedClasses,
                    )
                }

                it("${service}의 Controller는 ApiOnly를 단다") {
                    checkRule(
                        rule = classes()
                            .that()
                            .resideInAPackage("com.daon.commerce.$service..")
                            .and()
                            .areAnnotatedWith(org.springframework.web.bind.annotation.RestController::class.java)
                            .should()
                            .beAnnotatedWith("com.daon.commerce.$service.config.ApiOnly")
                            .allowEmptyShould(true),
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
                        .areAnnotatedWith(org.springframework.context.annotation.Configuration::class.java)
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
                            org.springframework.boot.context.properties.ConfigurationProperties::class.java,
                        )
                        .should()
                        .haveSimpleNameEndingWith("Properties"),
                    importedClasses = importedClasses,
                )
            }
        }
    })

private val SERVICES = listOf("order", "coupon", "notification", "user", "catalog")

private val SERVICES_WITH_COMMON = listOf("order", "coupon", "catalog")

private val ROLE_SERVICES = listOf("order", "coupon", "catalog")

private val ORDER_DOMAIN_DIRECTION = listOf("reconciliation", "cancel", "payment", "ordering", "outbox")

private const val DOMAIN_LAYER = "domain"
private const val APPLICATION_LAYER = "application"
private const val INFRA_LAYER = "infra"
private const val PRESENTATION_LAYER = "presentation"

private val FRAMEWORK_PACKAGES =
    arrayOf(
        "jakarta.persistence..",
        "org.hibernate..",
        "com.querydsl..",
        "tools.jackson..",
        "com.fasterxml.jackson..",
        "org.apache.kafka..",
        "org.springframework.kafka..",
        "org.springframework.data.redis..",
        "io.lettuce..",
    )

private fun importProductionClasses(): JavaClasses {
    return ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(SERVICES.map { service -> "com.daon.commerce.$service" })
}

private fun checkRule(
    rule: ArchRule,
    importedClasses: JavaClasses,
) {
    rule.check(importedClasses)
}
