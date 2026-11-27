package commerce.notification.config

import commerce.notification.application.DispatchPolicy
import commerce.notification.application.port.MessageSenderPort
import commerce.notification.infra.sender.FakeMessageSender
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
    fun messageSender(): MessageSenderPort {
        return FakeMessageSender()
    }

    @Bean
    fun dispatchPolicy(@Value("\${notification.max-attempts}") maxAttempts: Int): DispatchPolicy {
        return DispatchPolicy(maxAttempts)
    }
}
