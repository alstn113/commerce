pluginManagement {
    includeBuild("build-logic")
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention").version("1.0.0")
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "commerce"

include(":services:order:core")
include(":services:order:infra")
include(":services:order:api")
include(":services:order:worker")
include(":services:order:boot")

include(":services:coupon:core")
include(":services:coupon:infra")
include(":services:coupon:api")
include(":services:coupon:worker")
include(":services:coupon:boot")

include(":services:notification:core")
include(":services:notification:infra")
include(":services:notification:api")
include(":services:notification:worker")
include(":services:notification:boot")

include(":services:user:core")
include(":services:user:infra")
include(":services:user:api")
include(":services:user:boot")

include(":services:catalog:core")
include(":services:catalog:infra")
include(":services:catalog:api")
include(":services:catalog:worker")
include(":services:catalog:boot")

include(":services:display:core")
include(":services:display:infra")
include(":services:display:api")
include(":services:display:worker")
include(":services:display:boot")

include(":services:gateway:boot")

include(":tests:support")
include(":tests:system")
