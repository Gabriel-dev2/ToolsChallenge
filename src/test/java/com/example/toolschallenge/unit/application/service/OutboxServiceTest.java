package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.model.OutboxEvent;
import com.example.toolschallenge.domain.model.OutboxStatus;
import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.domain.model.Transacao;
import com.example.toolschallenge.infrastructure.persistence.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxServiceTest {
    @Mock OutboxEventRepository repository;
    @Mock JsonMapper jsonMapper;

    @Test
    void deveRegistrarEventoPendenteComTopicoConfigurado() {
        OutboxService service = new OutboxService(repository, jsonMapper);
        ReflectionTestUtils.setField(service, "topic", "pagamentos.test");
        when(jsonMapper.writeValueAsString(any())).thenReturn("{\"event\":true}");
        Transacao tx = Transacao.builder().id("tx-1").cartao("4444********1234").valor(new BigDecimal("10.00"))
                .dataHora(LocalDateTime.of(2026, 1, 1, 10, 0)).estabelecimento("Loja").nsu("1234567890")
                .status(StatusTransacao.AUTORIZADO).tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build();

        service.registrarEvento(tx, "PAGAMENTO_AUTORIZADO");

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(repository).save(captor.capture());
        OutboxEvent event = captor.getValue();
        assertThat(event.getId()).isNotBlank();
        assertThat(event.getAggregateId()).isEqualTo("tx-1");
        assertThat(event.getEventType()).isEqualTo("PAGAMENTO_AUTORIZADO");
        assertThat(event.getTopic()).isEqualTo("pagamentos.test");
        assertThat(event.getPayload()).isEqualTo("{\"event\":true}");
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getRetryCount()).isZero();
        assertThat(event.getCreatedAt()).isNotNull();
    }
}
