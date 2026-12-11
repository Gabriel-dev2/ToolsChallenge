package com.example.toolschallenge.domain.exception;

public class TransacaoNotFoundException extends RuntimeException {
    public TransacaoNotFoundException(String id) {
        super("Transacao nao encontrada para o id: " + id);
    }
}
