package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.model.IdempotencyRecord;
import com.example.toolschallenge.domain.model.IdempotencyStatus;
import com.example.toolschallenge.infrastructure.persistence.IdempotencyRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IdempotencyStoreTest {
    @Mock IdempotencyRepository repository;
    @Mock EntityManager entityManager;

    @Test
    void devePersistirRegistroInProgressComExpiracao() {
        IdempotencyStore store = store();
        store.insertInProgress("key", "PAGAMENTO", "hash", 24);
        verify(entityManager).persist(argThat(record -> {
            IdempotencyRecord value = (IdempotencyRecord) record;
            return value.getIdempotencyKey().equals("key")
                    && value.getOperation().equals("PAGAMENTO")
                    && value.getRequestHash().equals("hash")
                    && value.getStatus() == IdempotencyStatus.IN_PROGRESS
                    && value.getExpiresAt().isAfter(value.getCreatedAt());
        }));
        verify(entityManager).flush();
    }

    @Test
    void deveSubstituirRegistroExpirado() {
        IdempotencyStore store = store();
        store.replaceExpiredWithInProgress("key", "PAGAMENTO", "hash", 24);
        verify(repository).deleteById("key");
        verify(repository).flush();
        verify(entityManager).persist(any(IdempotencyRecord.class));
    }

    @Test
    void deveRetornarRegistroExistenteOuNulo() {
        IdempotencyStore store = store();
        when(repository.findById("key")).thenReturn(Optional.empty());
        store.findExisting("key");
        verify(repository).findById("key");
    }

    @Test
    void deveDeletarSomenteRegistroInProgress() {
        IdempotencyStore store = store();
        IdempotencyRecord inProgress = record(IdempotencyStatus.IN_PROGRESS);
        when(repository.findById("key")).thenReturn(Optional.of(inProgress));
        store.deleteIfInProgress("key");
        verify(repository).delete(inProgress);

        reset(repository);
        when(repository.findById("key")).thenReturn(Optional.of(record(IdempotencyStatus.COMPLETED)));
        store.deleteIfInProgress("key");
        verify(repository, never()).delete(any());
    }

    private IdempotencyStore store() {
        IdempotencyStore store = new IdempotencyStore(repository);
        ReflectionTestUtils.setField(store, "entityManager", entityManager);
        return store;
    }

    private IdempotencyRecord record(IdempotencyStatus status) {
        return IdempotencyRecord.builder().idempotencyKey("key").operation("PAGAMENTO").requestHash("hash")
                .status(status).createdAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).build();
    }
}
