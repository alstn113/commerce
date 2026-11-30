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
include(":services:order:app")

include(":services:coupon:core")
include(":services:coupon:infra")
include(":services:coupon:app")

include(":services:notification:core")
include(":services:notification:infra")
include(":services:notification:app")

include(":services:user:core")
include(":services:user:infra")
include(":services:user:app")

include(":services:catalog:core")
include(":services:catalog:infra")
include(":services:catalog:app")

include(":services:display:core")
include(":services:display:infra")
include(":services:display:app")

include(":services:gateway:app")

include(":tests:support")
include(":tests:system")
