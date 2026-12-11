package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.IdempotencyConflictException;
import com.example.toolschallenge.domain.exception.IdempotencyInProgressException;
import com.example.toolschallenge.domain.model.IdempotencyRecord;
import com.example.toolschallenge.domain.model.IdempotencyStatus;
import com.example.toolschallenge.infrastructure.persistence.IdempotencyRepository;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private final IdempotencyStore idempotencyStore;
    private final IdempotencyRepository idempotencyRepository;
    private final JsonMapper jsonMapper;

    @Value("${app.idempotency.ttl-hours:24}")
    private long ttlHours;

    public sealed interface AcquireResult<T>
            permits AcquireResult.Acquired, AcquireResult.Replay {

        record Acquired<T>(String scopedKey, String requestHash) implements AcquireResult<T> {
        }

        record Replay<T>(int httpStatus, T body) implements AcquireResult<T> {
        }
    }

    public <T> AcquireResult<T> acquireOrReplay(
            String scopedKey,
            String operation,
            Object payload,
            Class<T> responseType
    ) {
        String requestHash = sha256(serialize(payload));

        try {
            idempotencyStore.insertInProgress(scopedKey, operation, requestHash, ttlHours);
            return new AcquireResult.Acquired<>(scopedKey, requestHash);
        } catch (DataIntegrityViolationException | PersistenceException ex) {
            IdempotencyRecord existing = idempotencyStore.findExisting(scopedKey);
            if (existing == null) {
                throw new IdempotencyInProgressException("Requisicao concorrente detectada para chave: " + scopedKey);
            }
            if (existing.getExpiresAt().isBefore(Instant.now())) {
                idempotencyStore.replaceExpiredWithInProgress(scopedKey, operation, requestHash, ttlHours);
                return new AcquireResult.Acquired<>(scopedKey, requestHash);
            }
            if (!existing.getRequestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(
                        "Chave de idempotencia reutilizada com payload divergente."
                );
            }
            if (existing.getStatus() == IdempotencyStatus.IN_PROGRESS) {
                throw new IdempotencyInProgressException(
                        "Requisicao com a mesma chave de idempotencia ainda esta em processamento."
                );
            }

            T cachedResponse = jsonMapper.readValue(existing.getResponseBody(), responseType);
            return new AcquireResult.Replay<>(existing.getHttpStatus(), cachedResponse);
        }
    }

    public void markCompleted(String scopedKey, int httpStatus, Object responseBody) {
        IdempotencyRecord record = idempotencyRepository.findById(scopedKey)
                .orElseThrow(() -> new IllegalStateException("Registro de idempotencia nao encontrado: " + scopedKey));
        record.setStatus(IdempotencyStatus.COMPLETED);
        record.setHttpStatus(httpStatus);
        record.setResponseBody(serialize(responseBody));
        idempotencyRepository.save(record);
    }

    public void releaseIfInProgress(String scopedKey) {
        idempotencyStore.deleteIfInProgress(scopedKey);
    }

    private String serialize(Object value) {
        return jsonMapper.writeValueAsString(value);
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponivel", e);
        }
    }
}
