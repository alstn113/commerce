package commerce.notification.config

import commerce.notification.application.DispatchPolicy
import commerce.notification.infra.sender.FakeMessageSender
import commerce.notification.infra.sender.MessageVendor
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
class NotificationConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    @ConditionalOnMissingBean
    fun messageVendor(): MessageVendor {
        return FakeMessageSender()
    }

    @Bean
    fun dispatchPolicy(@Value("\${notification.max-attempts}") maxAttempts: Int): DispatchPolicy {
        return DispatchPolicy(maxAttempts)
    }
}
