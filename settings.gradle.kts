rootProject.name = "commerce"

include(":order:core")
include(":order:infra")
include(":order:app")

include(":coupon:core")
include(":coupon:infra")
include(":coupon:app")

include(":notification:core")
include(":notification:infra")
include(":notification:app")

include(":user:core")
include(":user:infra")
include(":user:app")

include(":catalog:core")
include(":catalog:infra")
include(":catalog:app")

include(":display:core")
include(":display:infra")
include(":display:app")

include(":gateway:app")

include(":system-test")
