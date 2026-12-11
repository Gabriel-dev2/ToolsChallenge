package com.example.toolschallenge.infrastructure.messaging;

import com.example.toolschallenge.domain.model.ProcessedEvent;
import com.example.toolschallenge.domain.model.ProcessedEventId;
import com.example.toolschallenge.infrastructure.persistence.ProcessedEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentEventConsumer {

    private final ProcessedEventRepository processedEventRepository;
    private final JsonMapper jsonMapper;

    @Value("${app.kafka.consumer-group:payment-audit-group}")
    private String consumerGroup;

    @KafkaListener(
            topics = "${app.kafka.topic:pagamentos.eventos}",
            groupId = "${app.kafka.consumer-group:payment-audit-group}",
            containerFactory = "kafkaListenerContainerFactory"
    )
    @Transactional
    public void onPaymentEvent(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        PaymentDomainEvent event = jsonMapper.readValue(record.value(), PaymentDomainEvent.class);
        ProcessedEventId processedId = new ProcessedEventId(event.eventId(), consumerGroup);

        if (processedEventRepository.existsById(processedId)) {
            log.info("Evento duplicado ignorado pelo consumidor idempotente: eventId={}, transacaoId={}",
                    event.eventId(), event.transacaoId());
            acknowledgment.acknowledge();
            return;
        }

        try {
            processedEventRepository.saveAndFlush(new ProcessedEvent(processedId, Instant.now()));
        } catch (DataIntegrityViolationException duplicateEx) {
            log.info("Concorrencia de entrega duplicada ignorada: eventId={}", event.eventId());
            acknowledgment.acknowledge();
            return;
        }

        log.info("Evento processado para auditoria/conciliacao: eventId={}, tipo={}, transacaoId={}, status={}",
                event.eventId(),
                event.eventType(),
                event.transacaoId(),
                event.payload().transacao().descricao().status());

        acknowledgment.acknowledge();
    }
}
