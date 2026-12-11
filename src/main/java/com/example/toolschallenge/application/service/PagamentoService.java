package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.BusinessRuleException;
import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import com.example.toolschallenge.web.dto.PagamentoRequest;
import com.example.toolschallenge.web.dto.PagamentoResponse;
import com.example.toolschallenge.web.mapper.TransacaoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PagamentoService {

    private static final int MAX_PARCELAS = 24;

    private final IdempotencyService idempotencyService;
    private final PagamentoTransactionalExecutor transactionalExecutor;
    private final TransacaoRepository transacaoRepository;

    public ExecutionResult<PagamentoResponse> processarPagamento(
            PagamentoRequest request,
            String idempotencyKeyHeader
    ) {
        BigDecimal valor = parseValorPositivo(request.transacao().descricao().valor());
        int parcelas = parseEValidarParcelas(
                request.transacao().formaPagamento().tipo(),
                request.transacao().formaPagamento().parcelas()
        );

        String scopedKey = resolveScopedKey(request.transacao().id(), idempotencyKeyHeader);
        IdempotencyService.AcquireResult<PagamentoResponse> acquire = idempotencyService.acquireOrReplay(
                scopedKey,
                "PAGAMENTO",
                request,
                PagamentoResponse.class
        );

        return switch (acquire) {
            case IdempotencyService.AcquireResult.Replay<PagamentoResponse> replay ->
                    new ExecutionResult<>(replay.httpStatus(), replay.body(), true);
            case IdempotencyService.AcquireResult.Acquired<PagamentoResponse> acquired -> {
                try {
                    yield transactionalExecutor.executarPagamento(
                            request,
                            acquired.scopedKey(),
                            valor,
                            parcelas
                    );
                } catch (RuntimeException ex) {
                    idempotencyService.releaseIfInProgress(acquired.scopedKey());
                    throw ex;
                }
            }
        };
    }

    @Transactional(readOnly = true)
    public PagamentoResponse consultarPorId(String id) {
        return transacaoRepository.findById(id)
                .map(TransacaoMapper::toResponse)
                .orElseThrow(() -> new TransacaoNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<PagamentoResponse> consultarTodos() {
        return transacaoRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(TransacaoMapper::toResponse)
                .toList();
    }

    private String resolveScopedKey(String transacaoId, String idempotencyKeyHeader) {
        if (idempotencyKeyHeader != null && !idempotencyKeyHeader.isBlank()) {
            return "PAY:" + idempotencyKeyHeader.trim();
        }
        return "PAY:TX:" + transacaoId;
    }

    private BigDecimal parseValorPositivo(String valorRaw) {
        BigDecimal valor = new BigDecimal(valorRaw);
        if (valor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("Valor da transacao deve ser maior que zero.");
        }
        return valor;
    }

    private int parseEValidarParcelas(TipoPagamento tipo, String parcelasRaw) {
        int parcelas = Integer.parseInt(parcelasRaw);
        if (tipo == TipoPagamento.AVISTA && parcelas != 1) {
            throw new BusinessRuleException("Pagamentos do tipo AVISTA devem possuir exatamente 1 parcela.");
        }
        if ((tipo == TipoPagamento.PARCELADO_LOJA || tipo == TipoPagamento.PARCELADO_EMISSOR)
                && (parcelas < 2 || parcelas > MAX_PARCELAS)) {
            throw new BusinessRuleException(
                    "Pagamentos parcelados devem possuir entre 2 e " + MAX_PARCELAS + " parcelas."
            );
        }
        return parcelas;
    }
}
