package com.example.toolschallenge.web.dto;

import com.example.toolschallenge.domain.model.TipoPagamento;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record FormaPagamentoDTO(
        @NotNull(message = "Tipo de pagamento e obrigatorio")
        TipoPagamento tipo,

        @NotBlank(message = "Quantidade de parcelas e obrigatoria")
        @Pattern(regexp = "^[1-9]\\d*$", message = "Parcelas deve ser um numero inteiro positivo")
        String parcelas
) {
}
