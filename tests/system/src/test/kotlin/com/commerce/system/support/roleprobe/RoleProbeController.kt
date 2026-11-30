package com.commerce.system.support.roleprobe

import com.commerce.catalog.config.ApiOnly
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class RoleProbeController {
    @GetMapping("/role-probe")
    fun probe(): String {
        return "api"
    }
}
