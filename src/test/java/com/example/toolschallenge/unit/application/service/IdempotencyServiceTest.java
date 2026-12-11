package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.IdempotencyConflictException;
import com.example.toolschallenge.domain.exception.IdempotencyInProgressException;
import com.example.toolschallenge.domain.model.IdempotencyRecord;
import com.example.toolschallenge.domain.model.IdempotencyStatus;
import com.example.toolschallenge.infrastructure.persistence.IdempotencyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {
    @Mock IdempotencyStore store;
    @Mock IdempotencyRepository repository;
    @Mock JsonMapper mapper;

    private IdempotencyService service() {
        IdempotencyService service = new IdempotencyService(store, repository, mapper);
        ReflectionTestUtils.setField(service, "ttlHours", 24L);
        return service;
    }

    @Test
    void deveCriarRegistroInProgressQuandoChaveForNova() {
        IdempotencyService service = service();
        when(mapper.writeValueAsString("payload")).thenReturn("{payload}");
        var result = service.acquireOrReplay("key", "PAGAMENTO", "payload", String.class);
        assertThat(result).isInstanceOf(IdempotencyService.AcquireResult.Acquired.class);
        assertThat(((IdempotencyService.AcquireResult.Acquired<?>) result).scopedKey()).isEqualTo("key");
        assertThat(((IdempotencyService.AcquireResult.Acquired<?>) result).requestHash()).hasSize(64);
        verify(store).insertInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
    }

    @Test
    void deveRejeitarPayloadDiferenteParaChaveExistente() {
        IdempotencyService service = service();
        when(mapper.writeValueAsString("payload")).thenReturn("{payload}");
        doThrow(new DataIntegrityViolationException("duplicate")).when(store)
                .insertInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
        when(store.findExisting("key")).thenReturn(record("another-hash", IdempotencyStatus.COMPLETED, Instant.now().plusSeconds(3600)));
        assertThatThrownBy(() -> service.acquireOrReplay("key", "PAGAMENTO", "payload", String.class))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void deveRejeitarChaveAindaEmProcessamento() {
        IdempotencyService service = service();
        when(mapper.writeValueAsString("payload")).thenReturn("{payload}");
        doThrow(new DataIntegrityViolationException("duplicate")).when(store)
                .insertInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
        when(store.findExisting("key")).thenReturn(record(hash("{payload}"), IdempotencyStatus.IN_PROGRESS, Instant.now().plusSeconds(3600)));
        assertThatThrownBy(() -> service.acquireOrReplay("key", "PAGAMENTO", "payload", String.class))
                .isInstanceOf(IdempotencyInProgressException.class);
    }

    @Test
    void deveReaproveitarChaveExpirada() {
        IdempotencyService service = service();
        when(mapper.writeValueAsString("payload")).thenReturn("{payload}");
        doThrow(new DataIntegrityViolationException("duplicate")).when(store)
                .insertInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
        when(store.findExisting("key")).thenReturn(record("old-hash", IdempotencyStatus.COMPLETED, Instant.now().minusSeconds(1)));
        var result = service.acquireOrReplay("key", "PAGAMENTO", "payload", String.class);
        assertThat(result).isInstanceOf(IdempotencyService.AcquireResult.Acquired.class);
        verify(store).replaceExpiredWithInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
    }

    @Test
    void deveRetornarRespostaCacheadaQuandoRequestJaFoiConcluido() {
        IdempotencyService service = service();
        when(mapper.writeValueAsString("payload")).thenReturn("{payload}");
        doThrow(new DataIntegrityViolationException("duplicate")).when(store)
                .insertInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
        when(store.findExisting("key")).thenReturn(record(hash("{payload}"), IdempotencyStatus.COMPLETED, Instant.now().plusSeconds(3600)));
        when(mapper.readValue("{response}", String.class)).thenReturn("cached");
        var result = service.acquireOrReplay("key", "PAGAMENTO", "payload", String.class);
        assertThat(result).isEqualTo(new IdempotencyService.AcquireResult.Replay<>(201, "cached"));
    }

    @Test
    void deveSinalizarConcorrenciaQuandoRegistroNaoForEncontrado() {
        IdempotencyService service = service();
        when(mapper.writeValueAsString("payload")).thenReturn("{payload}");
        doThrow(new DataIntegrityViolationException("duplicate")).when(store)
                .insertInProgress(eq("key"), eq("PAGAMENTO"), anyString(), eq(24L));
        when(store.findExisting("key")).thenReturn(null);
        assertThatThrownBy(() -> service.acquireOrReplay("key", "PAGAMENTO", "payload", String.class))
                .isInstanceOf(IdempotencyInProgressException.class);
    }

    @Test
    void deveMarcarRegistroComoCompletedEDelegarLiberacaoAoStore() {
        IdempotencyService service = service();
        IdempotencyRecord record = record("hash", IdempotencyStatus.IN_PROGRESS, Instant.now().plusSeconds(3600));
        when(repository.findById("key")).thenReturn(Optional.of(record));
        when(mapper.writeValueAsString("response")).thenReturn("{response}");
        service.markCompleted("key", 201, "response");
        assertThat(record.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);
        assertThat(record.getHttpStatus()).isEqualTo(201);
        assertThat(record.getResponseBody()).isEqualTo("{response}");
        verify(repository).save(record);
        service.releaseIfInProgress("key");
        verify(store).deleteIfInProgress("key");
    }

    @Test
    void deveFalharAoConcluirRegistroInexistente() {
        IdempotencyService service = service();
        when(repository.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.markCompleted("missing", 201, "response"))
                .isInstanceOf(IllegalStateException.class);
    }

    private IdempotencyRecord record(String hash, IdempotencyStatus status, Instant expiresAt) {
        return IdempotencyRecord.builder().idempotencyKey("key").operation("PAGAMENTO").requestHash(hash)
                .status(status).httpStatus(201).responseBody("{response}").createdAt(Instant.now())
                .expiresAt(expiresAt).build();
    }

    private String hash(String value) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
