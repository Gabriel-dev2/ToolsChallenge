package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.BusinessRuleException;
import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.domain.model.Transacao;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import com.example.toolschallenge.web.dto.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PagamentoServiceTest {
    @Mock IdempotencyService idempotencyService;
    @Mock PagamentoTransactionalExecutor executor;
    @Mock TransacaoRepository repository;

    private PagamentoService service;
    private PagamentoRequest request;
    private PagamentoResponse response;

    @BeforeEach
    void setUp() {
        service = new PagamentoService(idempotencyService, executor, repository);
        request = new PagamentoRequest(new TransacaoRequest("4444111122223333", "tx-1",
                new DescricaoRequest("25.00", LocalDateTime.of(2026, 1, 1, 10, 0), "Loja"),
                new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")));
        response = new PagamentoResponse(new TransacaoResponse("4444********3333", "tx-1",
                new DescricaoResponse("25.00", LocalDateTime.of(2026, 1, 1, 10, 0), "Loja", "1234567890", "123456789",
                        com.example.toolschallenge.domain.model.StatusTransacao.AUTORIZADO),
                new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")));
    }

    @Test
    void deveExecutarPagamentoComChaveDoHeader() {
        when(idempotencyService.acquireOrReplay(eq("PAY:chave-1"), eq("PAGAMENTO"), eq(request), eq(PagamentoResponse.class)))
                .thenReturn(new IdempotencyService.AcquireResult.Acquired<>("PAY:chave-1", "hash"));
        when(executor.executarPagamento(request, "PAY:chave-1", new BigDecimal("25.00"), 1))
                .thenReturn(new ExecutionResult<>(201, response, false));

        ExecutionResult<PagamentoResponse> result = service.processarPagamento(request, " chave-1 ");

        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.idempotentReplay()).isFalse();
        verify(executor).executarPagamento(request, "PAY:chave-1", new BigDecimal("25.00"), 1);
    }

    @Test
    void deveUsarIdDaTransacaoQuandoHeaderNaoForInformado() {
        when(idempotencyService.acquireOrReplay(eq("PAY:TX:tx-1"), anyString(), eq(request), eq(PagamentoResponse.class)))
                .thenReturn(new IdempotencyService.AcquireResult.Replay<>(201, response));
        ExecutionResult<PagamentoResponse> result = service.processarPagamento(request, " ");
        assertThat(result.idempotentReplay()).isTrue();
        verifyNoInteractions(executor);
    }

    @Test
    void deveRejeitarValorZeroAntesDeConsultarIdempotencia() {
        PagamentoRequest invalid = new PagamentoRequest(new TransacaoRequest("4444111122223333", "tx-1",
                new DescricaoRequest("0.00", LocalDateTime.now(), "Loja"), new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")));
        assertThatThrownBy(() -> service.processarPagamento(invalid, null)).isInstanceOf(BusinessRuleException.class);
        verifyNoInteractions(idempotencyService, executor);
    }

    @Test
    void deveRejeitarPagamentoAVistaComMaisDeUmaParcela() {
        PagamentoRequest invalid = new PagamentoRequest(new TransacaoRequest("4444111122223333", "tx-1",
                request.transacao().descricao(), new FormaPagamentoDTO(TipoPagamento.AVISTA, "2")));
        assertThatThrownBy(() -> service.processarPagamento(invalid, null)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("exatamente 1 parcela");
    }

    @Test
    void deveAceitarParcelamentoDentroDoIntervalo() {
        PagamentoRequest parcelado = new PagamentoRequest(new TransacaoRequest("4444111122223333", "tx-1",
                request.transacao().descricao(), new FormaPagamentoDTO(TipoPagamento.PARCELADO_EMISSOR, "24")));
        when(idempotencyService.acquireOrReplay(anyString(), anyString(), eq(parcelado), eq(PagamentoResponse.class)))
                .thenReturn(new IdempotencyService.AcquireResult.Replay<>(201, response));
        assertThat(service.processarPagamento(parcelado, null).httpStatus()).isEqualTo(201);
    }

    @Test
    void deveRejeitarParcelamentoForaDoIntervalo() {
        PagamentoRequest invalid = new PagamentoRequest(new TransacaoRequest("4444111122223333", "tx-1",
                request.transacao().descricao(), new FormaPagamentoDTO(TipoPagamento.PARCELADO_LOJA, "25")));
        assertThatThrownBy(() -> service.processarPagamento(invalid, null)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("entre 2 e 24");
    }

    @Test
    void deveLiberarChaveQuandoExecucaoFalhar() {
        when(idempotencyService.acquireOrReplay(anyString(), anyString(), any(), eq(PagamentoResponse.class)))
                .thenReturn(new IdempotencyService.AcquireResult.Acquired<>("PAY:TX:tx-1", "hash"));
        when(executor.executarPagamento(any(), anyString(), any(), anyInt())).thenThrow(new IllegalStateException("erro"));
        assertThatThrownBy(() -> service.processarPagamento(request, null)).isInstanceOf(IllegalStateException.class);
        verify(idempotencyService).releaseIfInProgress("PAY:TX:tx-1");
    }

    @Test
    void deveConsultarPorIdOuLancarNotFound() {
        when(repository.findById("tx-1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.consultarPorId("tx-1")).isInstanceOf(TransacaoNotFoundException.class);
        when(repository.findById("tx-1")).thenReturn(Optional.of(Transacao.builder().id("tx-1").cartao("4444****3333")
                .valor(new BigDecimal("1.00")).dataHora(LocalDateTime.now()).estabelecimento("Loja")
                .tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build()));
        assertThat(service.consultarPorId("tx-1").transacao().id()).isEqualTo("tx-1");
    }

    @Test
    void deveConsultarTodasAsTransacoes() {
        when(repository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of());
        assertThat(service.consultarTodos()).isEmpty();
        Transacao tx = Transacao.builder().id("tx-1").cartao("4444********3333")
                .valor(new BigDecimal("25.00")).dataHora(LocalDateTime.now()).estabelecimento("Loja")
                .nsu("1234567890").status(com.example.toolschallenge.domain.model.StatusTransacao.AUTORIZADO)
                .tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build();
        when(repository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(tx));
        assertThat(service.consultarTodos()).hasSize(1);
        assertThat(service.consultarTodos().getFirst().transacao().id()).isEqualTo("tx-1");
    }
}
