package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.model.IdempotencyRecord;
import com.example.toolschallenge.domain.model.IdempotencyStatus;
import com.example.toolschallenge.infrastructure.persistence.IdempotencyRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Repository
@RequiredArgsConstructor
public class IdempotencyStore {

    private final IdempotencyRepository idempotencyRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insertInProgress(String key, String operation, String requestHash, long ttlHours) {
        Instant now = Instant.now();
        IdempotencyRecord record = IdempotencyRecord.builder()
                .idempotencyKey(key)
                .operation(operation)
                .requestHash(requestHash)
                .status(IdempotencyStatus.IN_PROGRESS)
                .createdAt(now)
                .expiresAt(now.plus(ttlHours, ChronoUnit.HOURS))
                .build();
        entityManager.persist(record);
        entityManager.flush();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void replaceExpiredWithInProgress(String key, String operation, String requestHash, long ttlHours) {
        idempotencyRepository.deleteById(key);
        idempotencyRepository.flush();
        insertInProgress(key, operation, requestHash, ttlHours);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public IdempotencyRecord findExisting(String key) {
        return idempotencyRepository.findById(key).orElse(null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deleteIfInProgress(String key) {
        idempotencyRepository.findById(key)
                .filter(record -> record.getStatus() == IdempotencyStatus.IN_PROGRESS)
                .ifPresent(idempotencyRepository::delete);
    }
}
