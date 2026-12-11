package com.example.toolschallenge.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class DomainModelTest {

    @Test
    void tipoPagamentoDeveConverterValoresComEspacosECaixaDiferente() {
        assertThat(TipoPagamento.fromValor(" AVISTA ")).isEqualTo(TipoPagamento.AVISTA);
        assertThat(TipoPagamento.fromValor("parcelado loja")).isEqualTo(TipoPagamento.PARCELADO_LOJA);
        assertThat(TipoPagamento.fromValor("PARCELADO EMISSOR")).isEqualTo(TipoPagamento.PARCELADO_EMISSOR);
        assertThat(TipoPagamento.fromValor(null)).isNull();
        assertThat(TipoPagamento.PARCELADO_LOJA.getValor()).isEqualTo("PARCELADO LOJA");
    }

    @Test
    void tipoPagamentoDeveRejeitarValorDesconhecido() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> TipoPagamento.fromValor("CREDITO"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CREDITO");
    }

    @Test
    void transacaoDevePermitirEstornoSomenteQuandoAutorizada() {
        Transacao transacao = transacao(StatusTransacao.AUTORIZADO);
        assertThat(transacao.podeEstornar()).isTrue();
        assertThat(transacao.jaEstornada()).isFalse();
        transacao.cancelar();
        assertThat(transacao.getStatus()).isEqualTo(StatusTransacao.CANCELADO);
        assertThat(transacao.podeEstornar()).isFalse();
        assertThat(transacao.jaEstornada()).isTrue();
    }

    @Test
    void callbacksDeAuditoriaDevemAtualizarTimestamps() {
        Transacao transacao = transacao(StatusTransacao.AUTORIZADO);
        transacao.onCreate();
        Instant createdAt = transacao.getCreatedAt();
        assertThat(createdAt).isNotNull();
        assertThat(transacao.getUpdatedAt()).isEqualTo(createdAt);
        transacao.onUpdate();
        assertThat(transacao.getUpdatedAt()).isNotNull().isAfterOrEqualTo(createdAt);
    }

    @Test
    void idProcessadoDeveCompararPelosDoisComponentesDaChave() {
        ProcessedEventId first = new ProcessedEventId("event-1", "group-a");
        assertThat(first).isEqualTo(new ProcessedEventId("event-1", "group-a"));
        assertThat(first).isNotEqualTo(new ProcessedEventId("event-1", "group-b"));
        assertThat(first).isNotEqualTo(new ProcessedEventId("event-2", "group-a"));
    }

    private Transacao transacao(StatusTransacao status) {
        return Transacao.builder().id("tx-1").cartao("4444********1234")
                .valor(new java.math.BigDecimal("10.00"))
                .dataHora(LocalDateTime.of(2026, 1, 1, 10, 0))
                .estabelecimento("Loja teste").status(status)
                .tipoPagamento(TipoPagamento.AVISTA).parcelas(1).build();
    }
}
