package com.example.toolschallenge.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record PagamentoRequest(
        @NotNull(message = "Objeto transacao e obrigatorio")
        @Valid
        TransacaoRequest transacao
) {
}
