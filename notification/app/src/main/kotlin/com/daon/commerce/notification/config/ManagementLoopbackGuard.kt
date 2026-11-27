package com.daon.commerce.notification.config

import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.net.InetAddress

@Component
class ManagementLoopbackGuard(environment: Environment) {
    init {
        val portType = ManagementPortType.get(environment)
        check(portType != ManagementPortType.SAME) {
            "관리 포트는 서비스 포트와 달라야 합니다. 닫으려면 management.server.port를 -1로 둡니다."
        }
        if (portType == ManagementPortType.DIFFERENT) {
            val address = environment.getProperty(MANAGEMENT_ADDRESS_KEY)
            check(!address.isNullOrBlank() && InetAddress.getByName(address).isLoopbackAddress) {
                "관리 포트를 열면 management.server.address는 루프백이어야 합니다: $address"
            }
        }
    }

    companion object {
        private const val MANAGEMENT_ADDRESS_KEY = "management.server.address"
    }
}
