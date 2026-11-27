rootProject.name = "commerce"

val projectFlags = mutableMapOf<String, Set<String>>()

fun includeWithFlags(
    path: String,
    vararg flags: String,
) {
    include(path)
    projectFlags[path] = flags.toSet()
}

includeWithFlags(":order:core", "kotlin", "core")
includeWithFlags(":order:infra", "kotlin", "infra", "jpa", "kafka")
includeWithFlags(":order:app", "kotlin", "app", "kafka")

includeWithFlags(":coupon:core", "kotlin", "core")
includeWithFlags(":coupon:infra", "kotlin", "infra", "jpa", "kafka", "redis")
includeWithFlags(":coupon:app", "kotlin", "app", "kafka", "redis")

includeWithFlags(":notification:core", "kotlin", "core")
includeWithFlags(":notification:infra", "kotlin", "infra", "jpa")
includeWithFlags(":notification:app", "kotlin", "app", "kafka")

includeWithFlags(":system-test", "kotlin", "system-test")

gradle.extra["projectFlags"] = projectFlags
