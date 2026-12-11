package com.example.toolschallenge.web.mapper;

import com.example.toolschallenge.domain.model.Transacao;
import com.example.toolschallenge.web.dto.DescricaoResponse;
import com.example.toolschallenge.web.dto.FormaPagamentoDTO;
import com.example.toolschallenge.web.dto.PagamentoResponse;
import com.example.toolschallenge.web.dto.TransacaoResponse;

import java.math.RoundingMode;

public final class TransacaoMapper {

    private TransacaoMapper() {
    }

    public static PagamentoResponse toResponse(Transacao transacao) {
        String valorFormatado = transacao.getValor()
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();

        DescricaoResponse descricao = new DescricaoResponse(
                valorFormatado,
                transacao.getDataHora(),
                transacao.getEstabelecimento(),
                transacao.getNsu(),
                transacao.getCodigoAutorizacao(),
                transacao.getStatus()
        );

        FormaPagamentoDTO formaPagamento = new FormaPagamentoDTO(
                transacao.getTipoPagamento(),
                String.valueOf(transacao.getParcelas())
        );

        return new PagamentoResponse(new TransacaoResponse(
                transacao.getCartao(),
                transacao.getId(),
                descricao,
                formaPagamento
        ));
    }

    /**
     * Garante mascaramento PCI-DSS (ex: 4444********1234) mesmo se o cliente enviar PAN aberto.
     */
    public static String maskCard(String cartao) {
        if (cartao == null || cartao.length() < 8) {
            return cartao;
        }
        if (cartao.contains("*")) {
            return cartao;
        }
        String first4 = cartao.substring(0, 4);
        String last4 = cartao.substring(cartao.length() - 4);
        String maskedMiddle = "*".repeat(cartao.length() - 8);
        return first4 + maskedMiddle + last4;
    }
}
