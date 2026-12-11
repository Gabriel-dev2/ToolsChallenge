package com.example.toolschallenge.web.mapper;

import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.domain.model.Transacao;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class TransacaoMapperTest {

    @Test
    void deveMapearTodosOsCamposEFormatarValorComDuasCasas() {
        Transacao tx = Transacao.builder().id("tx-1").cartao("4444********1234")
                .valor(new BigDecimal("12.5")).dataHora(LocalDateTime.of(2026, 12, 1, 12, 30))
                .estabelecimento("Mercado").nsu("1234567890").codigoAutorizacao("123456789")
                .status(StatusTransacao.AUTORIZADO).tipoPagamento(TipoPagamento.PARCELADO_LOJA)
                .parcelas(3).build();

        var response = TransacaoMapper.toResponse(tx);

        assertThat(response.transacao().id()).isEqualTo("tx-1");
        assertThat(response.transacao().cartao()).isEqualTo("4444********1234");
        assertThat(response.transacao().descricao().valor()).isEqualTo("12.50");
        assertThat(response.transacao().descricao().nsu()).isEqualTo("1234567890");
        assertThat(response.transacao().descricao().codigoAutorizacao()).isEqualTo("123456789");
        assertThat(response.transacao().descricao().status()).isEqualTo(StatusTransacao.AUTORIZADO);
        assertThat(response.transacao().formaPagamento().tipo()).isEqualTo(TipoPagamento.PARCELADO_LOJA);
        assertThat(response.transacao().formaPagamento().parcelas()).isEqualTo("3");
    }

    @Test
    void deveMascararCartaoAbertoSemAlterarCartaoJaMascarado() {
        assertThat(TransacaoMapper.maskCard("4444111122223333")).isEqualTo("4444********3333");
        assertThat(TransacaoMapper.maskCard("4444*****3333")).isEqualTo("4444*****3333");
        assertThat(TransacaoMapper.maskCard("1234567")).isEqualTo("1234567");
        assertThat(TransacaoMapper.maskCard(null)).isNull();
    }
}
