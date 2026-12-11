package com.example.toolschallenge.web.controller;

import com.example.toolschallenge.domain.exception.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import org.springframework.mock.http.MockHttpInputMessage;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void notFoundDeveRetornar404() {
        var problem = handler.handleNotFound(new TransacaoNotFoundException("tx-1"));
        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("Transacao nao encontrada");
    }

    @Test
    void conflitosDeveRetornar409() {
        var duplicate = handler.handleConflict(new DuplicateTransacaoIdException("tx-1"));
        var inProgress = handler.handleConflict(new IdempotencyInProgressException("em andamento"));
        assertThat(duplicate.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(inProgress.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
    }

    @Test
    void regrasDeNegocioEConflitoDePayloadDeveRetornar422() {
        var business = handler.handleUnprocessable(new BusinessRuleException("regra"));
        var idem = handler.handleUnprocessable(new IdempotencyConflictException("payload divergente"));
        assertThat(business.getStatus()).isEqualTo(422);
        assertThat(idem.getStatus()).isEqualTo(422);
    }

    @Test
    void validacaoDeveRetornar400ComMapaDeCampos() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "cartao", "Cartao obrigatorio"));
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(null, binding);
        var problem = handler.handleValidation(exception);
        assertThat(problem.getStatus()).isEqualTo(400);
        java.util.Map<?, ?> errors = (java.util.Map<?, ?>) problem.getProperties().get("errors");
        assertThat(errors.get("cartao")).isEqualTo("Cartao obrigatorio");
    }

    @Test
    void jsonMalformadoDeveRetornar400() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                "invalid json", new MockHttpInputMessage("{".getBytes()));
        var problem = handler.handleUnreadable(exception);
        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("Erro de leitura do JSON");
    }
}
