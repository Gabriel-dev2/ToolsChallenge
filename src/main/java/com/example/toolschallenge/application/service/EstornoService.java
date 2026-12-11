package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import com.example.toolschallenge.web.dto.PagamentoResponse;
import com.example.toolschallenge.web.mapper.TransacaoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EstornoService {

    private final IdempotencyService idempotencyService;
    private final PagamentoTransactionalExecutor transactionalExecutor;
    private final TransacaoRepository transacaoRepository;

    public ExecutionResult<PagamentoResponse> estornar(String id, String idempotencyKeyHeader) {
        String scopedKey = resolveScopedKey(id, idempotencyKeyHeader);
        IdempotencyService.AcquireResult<PagamentoResponse> acquire = idempotencyService.acquireOrReplay(
                scopedKey,
                "ESTORNO",
                id,
                PagamentoResponse.class
        );

        return switch (acquire) {
            case IdempotencyService.AcquireResult.Replay<PagamentoResponse> replay ->
                    new ExecutionResult<>(replay.httpStatus(), replay.body(), true);
            case IdempotencyService.AcquireResult.Acquired<PagamentoResponse> acquired -> {
                try {
                    yield transactionalExecutor.executarEstorno(id, acquired.scopedKey());
                } catch (RuntimeException ex) {
                    idempotencyService.releaseIfInProgress(acquired.scopedKey());
                    throw ex;
                }
            }
        };
    }

    @Transactional(readOnly = true)
    public PagamentoResponse consultarEstornoPorId(String id) {
        return transacaoRepository.findById(id)
                .filter(transacao -> transacao.getStatus() == StatusTransacao.CANCELADO)
                .map(TransacaoMapper::toResponse)
                .orElseThrow(() -> new TransacaoNotFoundException(id));
    }

    private String resolveScopedKey(String id, String idempotencyKeyHeader) {
        if (idempotencyKeyHeader != null && !idempotencyKeyHeader.isBlank()) {
            return "REFUND:" + id + ":" + idempotencyKeyHeader.trim();
        }
        return "REFUND:TX:" + id;
    }
}
