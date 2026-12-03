package com.commerce.user.config

import com.commerce.user.domain.PasswordPolicy

// 왜: local 프로필에서만 쓰는 필수 값이라 ConfigurationPropertiesScan에 잡히지 않게 하고 LocalAdminInitializer가 그때만 바인딩한다
data class LocalAdminProperties(val email: String, val name: String, val password: String) {
    init {
        require(email.isNotBlank() && name.isNotBlank()) {
            "user.local-admin.email과 name은 비어 있으면 안 됩니다"
        }
        require(password.length >= MIN_PASSWORD_LENGTH && !PasswordPolicy.exceedsMaxBytes(password)) {
            "user.local-admin.password는 ${MIN_PASSWORD_LENGTH}자 이상, UTF-8로 ${PasswordPolicy.MAX_BYTES}바이트 이하여야 합니다"
        }
    }

    companion object {
        private const val MIN_PASSWORD_LENGTH = 8
    }
}
