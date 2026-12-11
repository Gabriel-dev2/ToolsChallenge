package com.example.toolschallenge.web.controller;

import com.example.toolschallenge.domain.exception.BusinessRuleException;
import com.example.toolschallenge.domain.exception.DuplicateTransacaoIdException;
import com.example.toolschallenge.domain.exception.IdempotencyConflictException;
import com.example.toolschallenge.domain.exception.IdempotencyInProgressException;
import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(TransacaoNotFoundException.class)
    public ProblemDetail handleNotFound(TransacaoNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Transacao nao encontrada");
        return problem;
    }

    @ExceptionHandler({DuplicateTransacaoIdException.class, IdempotencyInProgressException.class})
    public ProblemDetail handleConflict(RuntimeException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Conflito de transacao ou idempotencia");
        return problem;
    }

    @ExceptionHandler({IdempotencyConflictException.class, BusinessRuleException.class})
    public ProblemDetail handleUnprocessable(RuntimeException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(422), ex.getMessage());
        problem.setTitle("Regra de negocio ou idempotencia violada");
        return problem;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        err -> err.getDefaultMessage() != null ? err.getDefaultMessage() : "Valor invalido",
                        (a, b) -> a
                ));

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Erro de validacao nos campos da requisicao"
        );
        problem.setTitle("Requisicao invalida");
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadable(HttpMessageNotReadableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "JSON malformado ou formato de campo invalido (verifique dataHora 'dd/MM/yyyy HH:mm:ss' e formaPagamento.tipo)"
        );
        problem.setTitle("Erro de leitura do JSON");
        return problem;
    }
}
