package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.model.ResultadoAutorizacao;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;

@Service
public class AuthorizerService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final BigDecimal maxAmount;

    public AuthorizerService(@Value("${app.authorizer.max-amount:10000.00}") BigDecimal maxAmount) {
        this.maxAmount = maxAmount;
    }

    public ResultadoAutorizacao autorizar(String cartaoMascarado, BigDecimal valor) {
        String nsu = gerarDigitos(10);

        if (valor.compareTo(maxAmount) > 0 || (cartaoMascarado != null && cartaoMascarado.endsWith("0000"))) {
            return new ResultadoAutorizacao.Negado(nsu, "Transacao negada pela politica do emissor");
        }

        String codigoAutorizacao = gerarDigitos(9);
        return new ResultadoAutorizacao.Autorizado(nsu, codigoAutorizacao);
    }

    private String gerarDigitos(int tamanho) {
        StringBuilder sb = new StringBuilder(tamanho);
        for (int i = 0; i < tamanho; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        return sb.toString();
    }
}
