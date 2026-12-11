package com.example.toolschallenge.web.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record DescricaoRequest(
        @NotBlank(message = "Valor e obrigatorio")
        @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Valor deve ser numerico positivo com ate 2 casas decimais")
        String valor,

        @NotNull(message = "Data e hora sao obrigatorias")
        @JsonFormat(pattern = "dd/MM/yyyy HH:mm:ss")
        LocalDateTime dataHora,

        @NotBlank(message = "Estabelecimento e obrigatorio")
        @Size(max = 120, message = "Estabelecimento deve ter no maximo 120 caracteres")
        String estabelecimento
) {
}
