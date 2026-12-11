package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.model.ResultadoAutorizacao;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorizerServiceTest {

    private final AuthorizerService service = new AuthorizerService(new BigDecimal("1000.00"));

    @Test
    void deveAutorizarValorAbaixoDoLimite() {
        ResultadoAutorizacao result = service.autorizar("4444********1234", new BigDecimal("999.99"));
        assertThat(result).isInstanceOf(ResultadoAutorizacao.Autorizado.class);
        assertThat(result.nsu()).matches("\\d{10}");
        assertThat(((ResultadoAutorizacao.Autorizado) result).codigoAutorizacao()).matches("\\d{9}");
    }

    @Test
    void deveNegarValorAcimaDoLimite() {
        ResultadoAutorizacao result = service.autorizar("4444********1234", new BigDecimal("1000.01"));
        assertThat(result).isInstanceOf(ResultadoAutorizacao.Negado.class);
        assertThat(result.nsu()).matches("\\d{10}");
    }

    @Test
    void deveNegarCartaoComFinalBloqueado() {
        ResultadoAutorizacao result = service.autorizar("4444********0000", new BigDecimal("10.00"));
        assertThat(result).isInstanceOf(ResultadoAutorizacao.Negado.class);
    }

    @Test
    void deveAceitarCartaoNuloQuandoValorEstiverDentroDoLimite() {
        assertThat(service.autorizar(null, new BigDecimal("10.00")))
                .isInstanceOf(ResultadoAutorizacao.Autorizado.class);
    }
}
