package com.example.toolschallenge.infrastructure.messaging;

import com.example.toolschallenge.web.dto.PagamentoResponse;

import java.time.Instant;

public record PaymentDomainEvent(
        String eventId,
        String eventType,
        String transacaoId,
        Instant occurredAt,
        PagamentoResponse payload
) {
}
