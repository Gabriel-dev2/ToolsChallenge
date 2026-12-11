package com.example.toolschallenge.domain.model;

/**
 * Representa o resultado da etapa de autorizacao bancaria (Java 25 sealed hierarchy).
 */
public sealed interface ResultadoAutorizacao
        permits ResultadoAutorizacao.Autorizado, ResultadoAutorizacao.Negado {

    String nsu();

    record Autorizado(String nsu, String codigoAutorizacao) implements ResultadoAutorizacao {
    }

    record Negado(String nsu, String motivo) implements ResultadoAutorizacao {
    }
}
