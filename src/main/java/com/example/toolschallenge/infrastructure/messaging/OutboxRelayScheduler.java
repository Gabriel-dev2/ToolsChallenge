package com.example.toolschallenge.infrastructure.messaging;

import com.example.toolschallenge.domain.model.OutboxEvent;
import com.example.toolschallenge.domain.model.OutboxStatus;
import com.example.toolschallenge.infrastructure.persistence.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Value("${app.outbox.max-retries:5}")
    private int maxRetries;

    @Scheduled(fixedDelayString = "${app.outbox.relay-delay-ms:1000}")
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEvent> pendingEvents =
                outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);

        for (OutboxEvent event : pendingEvents) {
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(
                        event.getTopic(),
                        event.getAggregateId(),
                        event.getPayload()
                );
                record.headers().add("event-id", event.getId().getBytes(StandardCharsets.UTF_8));
                record.headers().add("event-type", event.getEventType().getBytes(StandardCharsets.UTF_8));

                kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);

                event.setStatus(OutboxStatus.SENT);
                event.setPublishedAt(Instant.now());
            } catch (Exception ex) {
                int attempts = event.getRetryCount() + 1;
                event.setRetryCount(attempts);
                if (attempts >= maxRetries) {
                    event.setStatus(OutboxStatus.FAILED);
                    log.error("Evento Outbox {} excedeu maximo de tentativas e foi marcado como FAILED", event.getId(), ex);
                } else {
                    log.warn("Falha ao publicar evento Outbox {} (tentativa {}/{}): {}",
                            event.getId(), attempts, maxRetries, ex.getMessage());
                }
            }
            outboxEventRepository.save(event);
        }
    }
}
