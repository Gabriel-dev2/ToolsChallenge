package com.example.toolschallenge.infrastructure.messaging;

import com.example.toolschallenge.domain.model.ProcessedEventId;
import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.infrastructure.persistence.ProcessedEventRepository;
import com.example.toolschallenge.web.dto.*;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentEventConsumerTest {
    @Mock ProcessedEventRepository repository;
    @Mock JsonMapper jsonMapper;
    @Mock Acknowledgment acknowledgment;
    private PaymentEventConsumer consumer;
    private PaymentDomainEvent event;

    @BeforeEach
    void setUp() {
        consumer = new PaymentEventConsumer(repository, jsonMapper);
        ReflectionTestUtils.setField(consumer, "consumerGroup", "audit-group");
        PagamentoResponse payload = new PagamentoResponse(new TransacaoResponse("4444********1234", "tx-1",
                new DescricaoResponse("10.00", LocalDateTime.of(2026, 1, 1, 10, 0), "Loja", "1234567890", "123456789", StatusTransacao.AUTORIZADO),
                new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")));
        event = new PaymentDomainEvent("event-1", "PAGAMENTO_AUTORIZADO", "tx-1", Instant.now(), payload);
    }

    @Test
    void deveRegistrarEventoNovoEConfirmarOffset() {
        when(jsonMapper.readValue("{}", PaymentDomainEvent.class)).thenReturn(event);
        when(repository.existsById(new ProcessedEventId("event-1", "audit-group"))).thenReturn(false);
        consumer.onPaymentEvent(new ConsumerRecord<>("pagamentos.eventos", 0, 0L, "tx-1", "{}"), acknowledgment);
        verify(repository).saveAndFlush(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void deveIgnorarEventoJaProcessadoEConfirmarOffset() {
        when(jsonMapper.readValue("{}", PaymentDomainEvent.class)).thenReturn(event);
        when(repository.existsById(new ProcessedEventId("event-1", "audit-group"))).thenReturn(true);
        consumer.onPaymentEvent(new ConsumerRecord<>("pagamentos.eventos", 0, 0L, "tx-1", "{}"), acknowledgment);
        verify(repository, never()).saveAndFlush(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void deveTratarDuplicidadePorConcorrenciaComoEventoJaProcessado() {
        when(jsonMapper.readValue("{}", PaymentDomainEvent.class)).thenReturn(event);
        when(repository.existsById(new ProcessedEventId("event-1", "audit-group"))).thenReturn(false);
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
        consumer.onPaymentEvent(new ConsumerRecord<>("pagamentos.eventos", 0, 0L, "tx-1", "{}"), acknowledgment);
        verify(acknowledgment).acknowledge();
    }
}
