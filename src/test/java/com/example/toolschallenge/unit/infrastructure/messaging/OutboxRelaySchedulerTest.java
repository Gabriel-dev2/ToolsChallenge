package com.example.toolschallenge.infrastructure.messaging;

import com.example.toolschallenge.domain.model.OutboxEvent;
import com.example.toolschallenge.domain.model.OutboxStatus;
import com.example.toolschallenge.infrastructure.persistence.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxRelaySchedulerTest {
    @Mock OutboxEventRepository repository;
    @Mock KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void devePublicarEventoEAtualizarStatusParaSent() {
        OutboxRelayScheduler scheduler = new OutboxRelayScheduler(repository, kafkaTemplate);
        OutboxEvent event = event();
        when(repository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        scheduler.relayPendingEvents();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        assertThat(captor.getValue().topic()).isEqualTo("pagamentos.eventos");
        assertThat(captor.getValue().key()).isEqualTo("tx-1");
        assertThat(captor.getValue().headers().lastHeader("event-id").value()).isEqualTo("event-1".getBytes());
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(event.getPublishedAt()).isNotNull();
        verify(repository).save(event);
    }

    @Test
    void deveIncrementarTentativaQuandoKafkaFalhar() {
        OutboxRelayScheduler scheduler = new OutboxRelayScheduler(repository, kafkaTemplate);
        OutboxEvent event = event();
        when(repository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka indisponivel")));
        ReflectionTestUtils.setField(scheduler, "maxRetries", 5);

        scheduler.relayPendingEvents();

        assertThat(event.getRetryCount()).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        verify(repository).save(event);
    }

    @Test
    void deveMarcarEventoComoFailedAoAtingirLimiteDeTentativas() {
        OutboxRelayScheduler scheduler = new OutboxRelayScheduler(repository, kafkaTemplate);
        OutboxEvent event = event();
        event.setRetryCount(4);
        when(repository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(new RuntimeException("erro")));
        ReflectionTestUtils.setField(scheduler, "maxRetries", 5);

        scheduler.relayPendingEvents();

        assertThat(event.getRetryCount()).isEqualTo(5);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
    }

    @Test
    void naoDevePublicarQuandoNaoHouverEventosPendentes() {
        OutboxRelayScheduler scheduler = new OutboxRelayScheduler(repository, kafkaTemplate);
        when(repository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)).thenReturn(List.of());
        scheduler.relayPendingEvents();
        verifyNoInteractions(kafkaTemplate);
    }

    private OutboxEvent event() {
        return OutboxEvent.builder().id("event-1").aggregateId("tx-1").eventType("PAGAMENTO_AUTORIZADO")
                .topic("pagamentos.eventos").payload("{}").status(OutboxStatus.PENDING).retryCount(0)
                .createdAt(Instant.now()).build();
    }
}
