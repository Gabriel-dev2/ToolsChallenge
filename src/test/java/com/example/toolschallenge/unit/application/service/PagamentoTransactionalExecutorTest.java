package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.BusinessRuleException;
import com.example.toolschallenge.domain.exception.DuplicateTransacaoIdException;
import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import com.example.toolschallenge.domain.model.*;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import com.example.toolschallenge.web.dto.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PagamentoTransactionalExecutorTest {
    @Mock TransacaoRepository repository;
    @Mock AuthorizerService authorizer;
    @Mock OutboxService outbox;
    @Mock IdempotencyService idempotency;
    private PagamentoTransactionalExecutor executor;
    private PagamentoRequest request;

    @BeforeEach
    void setUp() {
        executor = new PagamentoTransactionalExecutor(repository, authorizer, outbox, idempotency);
        request = new PagamentoRequest(new TransacaoRequest("4444111122223333", "tx-1",
                new DescricaoRequest("12.345", LocalDateTime.of(2026, 1, 1, 10, 0), "Loja"),
                new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")));
    }

    @Test
    void devePersistirPagamentoAutorizadoEPublicarEventoOutbox() {
        when(repository.existsById("tx-1")).thenReturn(false);
        when(authorizer.autorizar("4444********3333", new BigDecimal("12.345")))
                .thenReturn(new ResultadoAutorizacao.Autorizado("1234567890", "987654321"));
        when(repository.saveAndFlush(any(Transacao.class))).thenAnswer(inv -> inv.getArgument(0));

        var result = executor.executarPagamento(request, "PAY:key", new BigDecimal("12.345"), 1);

        ArgumentCaptor<Transacao> captor = ArgumentCaptor.forClass(Transacao.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getValor()).isEqualByComparingTo("12.35");
        assertThat(captor.getValue().getStatus()).isEqualTo(StatusTransacao.AUTORIZADO);
        assertThat(captor.getValue().getCartao()).isEqualTo("4444********3333");
        verify(outbox).registrarEvento(captor.getValue(), "PAGAMENTO_AUTORIZADO");
        verify(idempotency).markCompleted(eq("PAY:key"), eq(201), any(PagamentoResponse.class));
        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.body().transacao().descricao().status()).isEqualTo(StatusTransacao.AUTORIZADO);
    }

    @Test
    void devePersistirPagamentoNegadoSemCodigoAutorizacao() {
        when(repository.existsById("tx-1")).thenReturn(false);
        when(authorizer.autorizar(anyString(), any())).thenReturn(new ResultadoAutorizacao.Negado("1234567890", "negado"));
        when(repository.saveAndFlush(any(Transacao.class))).thenAnswer(inv -> inv.getArgument(0));
        var result = executor.executarPagamento(request, "PAY:key", new BigDecimal("12.34"), 1);
        assertThat(result.body().transacao().descricao().status()).isEqualTo(StatusTransacao.NEGADO);
        assertThat(result.body().transacao().descricao().codigoAutorizacao()).isNull();
        verify(outbox).registrarEvento(any(Transacao.class), eq("PAGAMENTO_NEGADO"));
    }

    @Test
    void deveRejeitarIdJaExistente() {
        when(repository.existsById("tx-1")).thenReturn(true);
        assertThatThrownBy(() -> executor.executarPagamento(request, "PAY:key", BigDecimal.TEN, 1))
                .isInstanceOf(DuplicateTransacaoIdException.class);
        verifyNoInteractions(authorizer, outbox, idempotency);
    }

    @Test
    void deveConverterViolacaoDeIntegridadeEmIdDuplicado() {
        when(repository.existsById("tx-1")).thenReturn(false);
        when(authorizer.autorizar(anyString(), any())).thenReturn(new ResultadoAutorizacao.Autorizado("1234567890", "123456789"));
        when(repository.saveAndFlush(any(Transacao.class))).thenThrow(new DataIntegrityViolationException("duplicate"));
        assertThatThrownBy(() -> executor.executarPagamento(request, "PAY:key", BigDecimal.TEN, 1))
                .isInstanceOf(DuplicateTransacaoIdException.class);
        verifyNoInteractions(outbox, idempotency);
    }

    @Test
    void deveEstornarTransacaoAutorizada() {
        Transacao tx = transacao(StatusTransacao.AUTORIZADO);
        when(repository.findById("tx-1")).thenReturn(Optional.of(tx));
        when(repository.saveAndFlush(tx)).thenReturn(tx);
        var result = executor.executarEstorno("tx-1", "REFUND:key");
        assertThat(tx.getStatus()).isEqualTo(StatusTransacao.CANCELADO);
        assertThat(result.httpStatus()).isEqualTo(200);
        verify(outbox).registrarEvento(tx, "PAGAMENTO_ESTORNADO");
        verify(idempotency).markCompleted(eq("REFUND:key"), eq(200), any(PagamentoResponse.class));
    }

    @Test
    void deveRetornarReplayQuandoTransacaoJaEstiverCancelada() {
        Transacao tx = transacao(StatusTransacao.CANCELADO);
        when(repository.findById("tx-1")).thenReturn(Optional.of(tx));
        var result = executor.executarEstorno("tx-1", "REFUND:key");
        assertThat(result.idempotentReplay()).isTrue();
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void deveRejeitarEstornoDeTransacaoNegada() {
        when(repository.findById("tx-1")).thenReturn(Optional.of(transacao(StatusTransacao.NEGADO)));
        assertThatThrownBy(() -> executor.executarEstorno("tx-1", "REFUND:key"))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("nao pode ser estornada");
        verifyNoInteractions(outbox, idempotency);
    }

    @Test
    void deveLancarNotFoundAoEstornarIdInexistente() {
        when(repository.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> executor.executarEstorno("missing", "REFUND:key"))
                .isInstanceOf(TransacaoNotFoundException.class);
    }

    private Transacao transacao(StatusTransacao status) {
        return Transacao.builder().id("tx-1").cartao("4444********1234").valor(new BigDecimal("10.00"))
                .dataHora(LocalDateTime.of(2026, 1, 1, 10, 0)).estabelecimento("Loja").nsu("1234567890")
                .status(status).tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build();
    }
}
