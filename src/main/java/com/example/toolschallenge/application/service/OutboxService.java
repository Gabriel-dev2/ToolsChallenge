package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.model.OutboxEvent;
import com.example.toolschallenge.domain.model.OutboxStatus;
import com.example.toolschallenge.domain.model.Transacao;
import com.example.toolschallenge.infrastructure.messaging.PaymentDomainEvent;
import com.example.toolschallenge.infrastructure.persistence.OutboxEventRepository;
import com.example.toolschallenge.web.mapper.TransacaoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;

    @Value("${app.kafka.topic:pagamentos.eventos}")
    private String topic;

    public void registrarEvento(Transacao transacao, String eventType) {
        String eventId = UUID.randomUUID().toString();
        Instant now = Instant.now();

        PaymentDomainEvent domainEvent = new PaymentDomainEvent(
                eventId,
                eventType,
                transacao.getId(),
                now,
                TransacaoMapper.toResponse(transacao)
        );

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .id(eventId)
                .aggregateId(transacao.getId())
                .eventType(eventType)
                .topic(topic)
                .payload(jsonMapper.writeValueAsString(domainEvent))
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(now)
                .build();

        outboxEventRepository.save(outboxEvent);
    }
}
