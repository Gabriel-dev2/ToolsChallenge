package com.example.toolschallenge.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TransacaoRequest(
        @NotBlank(message = "Numero do cartao e obrigatorio")
        @Pattern(
                regexp = "^(\\d{13,19}|\\d{4}\\*{5,11}\\d{4})$",
                message = "Cartao deve conter entre 13 e 19 digitos ou estar mascarado no formato 4444********1234"
        )
        String cartao,

        @NotBlank(message = "ID da transacao e obrigatorio")
        @Size(max = 64, message = "ID da transacao deve ter no maximo 64 caracteres")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "ID da transacao deve conter apenas letras, numeros, '-' ou '_'")
        String id,

        @NotNull(message = "Descricao da transacao e obrigatoria")
        @Valid
        DescricaoRequest descricao,

        @NotNull(message = "Forma de pagamento e obrigatoria")
        @Valid
        FormaPagamentoDTO formaPagamento
) {
}
