package com.example.toolschallenge.web.dto;

public record TransacaoResponse(
        String cartao,
        String id,
        DescricaoResponse descricao,
        FormaPagamentoDTO formaPagamento
) {
}
