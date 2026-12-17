package com.engineeringportfolio.auth.event;

import com.engineeringportfolio.auth.config.AuthProperties;
import com.engineeringportfolio.auth.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class AuthEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(AuthEventPublisher.class);

    private final ObjectProvider<KafkaTemplate<String, Object>> kafkaTemplateProvider;
    private final AuthProperties properties;

    public AuthEventPublisher(
            ObjectProvider<KafkaTemplate<String, Object>> kafkaTemplateProvider,
            AuthProperties properties
    ) {
        this.kafkaTemplateProvider = kafkaTemplateProvider;
        this.properties = properties;
    }

    public void publishUserRegistered(User user) {
        if (properties.kafka() == null || !properties.kafka().enabled()) {
            log.debug("Kafka publishing disabled; skipping user-registered event for userId={}", user.getId());
            return;
        }

        KafkaTemplate<String, Object> kafkaTemplate = kafkaTemplateProvider.getIfAvailable();
        if (kafkaTemplate == null) {
            log.warn("KafkaTemplate bean unavailable; skipping user-registered event for userId={}", user.getId());
            return;
        }

        String topic = properties.kafka().userRegisteredTopic();
        String correlationId = MDC.get("correlationId");
        DomainEventEnvelope<UserRegisteredPayload> envelope = DomainEventEnvelope.of(
                topic,
                correlationId,
                new UserRegisteredPayload(
                        user.getId(),
                        user.getUsername(),
                        user.getEmail(),
                        user.getRole().getClientValue()
                )
        );

        try {
            kafkaTemplate.send(topic, String.valueOf(user.getId()), envelope)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.warn("Failed to publish {} for userId={}: {}", topic, user.getId(), ex.getMessage());
                        } else {
                            log.info("Published {} eventId={} for userId={}", topic, envelope.eventId(), user.getId());
                        }
                    });
        } catch (Exception ex) {
            log.warn("Kafka broker unreachable when publishing {} for userId={}: {}", topic, user.getId(), ex.getMessage());
        }
    }
}
