package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.domain.model.Transacao;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import com.example.toolschallenge.web.dto.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EstornoServiceTest {
    @Mock IdempotencyService idempotencyService;
    @Mock PagamentoTransactionalExecutor executor;
    @Mock TransacaoRepository repository;

    @Test
    void deveExecutarEstornoComChaveEscopada() {
        EstornoService service = new EstornoService(idempotencyService, executor, repository);
        PagamentoResponse response = new PagamentoResponse(new TransacaoResponse("4444********1234", "tx-1",
                new DescricaoResponse("10.00", LocalDateTime.now(), "Loja", "1234567890", null, StatusTransacao.CANCELADO),
                new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")));
        when(idempotencyService.acquireOrReplay("REFUND:tx-1:key", "ESTORNO", "tx-1", PagamentoResponse.class))
                .thenReturn(new IdempotencyService.AcquireResult.Acquired<>("REFUND:tx-1:key", "hash"));
        when(executor.executarEstorno("tx-1", "REFUND:tx-1:key")).thenReturn(new ExecutionResult<>(200, response, false));

        var result = service.estornar("tx-1", " key ");

        assertThat(result.httpStatus()).isEqualTo(200);
        verify(executor).executarEstorno("tx-1", "REFUND:tx-1:key");
    }

    @Test
    void deveReproduzirRespostaIdempotenteSemExecutarNovamente() {
        EstornoService service = new EstornoService(idempotencyService, executor, repository);
        when(idempotencyService.acquireOrReplay("REFUND:TX:tx-1", "ESTORNO", "tx-1", PagamentoResponse.class))
                .thenReturn(new IdempotencyService.AcquireResult.Replay<>(200, null));
        assertThat(service.estornar("tx-1", null).idempotentReplay()).isTrue();
        verifyNoInteractions(executor);
    }

    @Test
    void deveLiberarChaveQuandoEstornoFalhar() {
        EstornoService service = new EstornoService(idempotencyService, executor, repository);
        when(idempotencyService.acquireOrReplay(anyString(), anyString(), anyString(), eq(PagamentoResponse.class)))
                .thenReturn(new IdempotencyService.AcquireResult.Acquired<>("REFUND:TX:tx-1", "hash"));
        when(executor.executarEstorno(anyString(), anyString())).thenThrow(new IllegalStateException("erro"));
        assertThatThrownBy(() -> service.estornar("tx-1", null)).isInstanceOf(IllegalStateException.class);
        verify(idempotencyService).releaseIfInProgress("REFUND:TX:tx-1");
    }

    @Test
    void consultaDeEstornoDeveMapearTransacaoCancelada() {
        EstornoService service = new EstornoService(idempotencyService, executor, repository);
        when(repository.findById("tx-1")).thenReturn(Optional.of(Transacao.builder().id("tx-1").cartao("4444********1234")
                .valor(new BigDecimal("10.00")).dataHora(LocalDateTime.now()).estabelecimento("Loja")
                .status(StatusTransacao.CANCELADO).tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build()));
        assertThat(service.consultarEstornoPorId("tx-1").transacao().descricao().status()).isEqualTo(StatusTransacao.CANCELADO);
    }

    @Test
    void consultaDeEstornoDeveRetornarSomenteTransacaoCancelada() {
        EstornoService service = new EstornoService(idempotencyService, executor, repository);
        when(repository.findById("tx-1")).thenReturn(Optional.of(Transacao.builder().id("tx-1").cartao("4444********1234")
                .valor(new BigDecimal("10.00")).dataHora(LocalDateTime.now()).estabelecimento("Loja")
                .status(StatusTransacao.AUTORIZADO).tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build()));
        assertThatThrownBy(() -> service.consultarEstornoPorId("tx-1")).isInstanceOf(TransacaoNotFoundException.class);
        when(repository.findById("tx-1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.consultarEstornoPorId("tx-1")).isInstanceOf(TransacaoNotFoundException.class);
    }
}
