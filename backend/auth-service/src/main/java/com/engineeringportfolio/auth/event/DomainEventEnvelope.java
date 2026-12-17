package com.engineeringportfolio.auth.event;

import java.time.Instant;
import java.util.UUID;

public record DomainEventEnvelope<T>(
        String eventId,
        String eventType,
        Instant occurredAt,
        String correlationId,
        T payload
) {
    public static <T> DomainEventEnvelope<T> of(String eventType, String correlationId, T payload) {
        return new DomainEventEnvelope<>(
                UUID.randomUUID().toString(),
                eventType,
                Instant.now(),
                correlationId != null ? correlationId : UUID.randomUUID().toString(),
                payload
        );
    }
}
