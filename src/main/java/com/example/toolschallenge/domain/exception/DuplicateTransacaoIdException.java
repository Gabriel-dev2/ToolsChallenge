package com.example.toolschallenge.domain.exception;

public class DuplicateTransacaoIdException extends RuntimeException {
    public DuplicateTransacaoIdException(String id) {
        super("Ja existe uma transacao registrada com o id: " + id);
    }
}
