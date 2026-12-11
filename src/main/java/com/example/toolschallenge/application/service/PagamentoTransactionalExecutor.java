package com.example.toolschallenge.application.service;

import com.example.toolschallenge.domain.exception.BusinessRuleException;
import com.example.toolschallenge.domain.exception.DuplicateTransacaoIdException;
import com.example.toolschallenge.domain.exception.TransacaoNotFoundException;
import com.example.toolschallenge.domain.model.ResultadoAutorizacao;
import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.domain.model.Transacao;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import com.example.toolschallenge.web.dto.PagamentoRequest;
import com.example.toolschallenge.web.dto.PagamentoResponse;
import com.example.toolschallenge.web.dto.TransacaoRequest;
import com.example.toolschallenge.web.mapper.TransacaoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Component
@RequiredArgsConstructor
public class PagamentoTransactionalExecutor {

    private final TransacaoRepository transacaoRepository;
    private final AuthorizerService authorizerService;
    private final OutboxService outboxService;
    private final IdempotencyService idempotencyService;

    @Transactional
    public ExecutionResult<PagamentoResponse> executarPagamento(
            PagamentoRequest request,
            String scopedKey,
            BigDecimal valor,
            int parcelas
    ) {
        TransacaoRequest txReq = request.transacao();
        if (transacaoRepository.existsById(txReq.id())) {
            throw new DuplicateTransacaoIdException(txReq.id());
        }

        String cartaoMascarado = TransacaoMapper.maskCard(txReq.cartao());
        ResultadoAutorizacao resultado = authorizerService.autorizar(cartaoMascarado, valor);

        String nsu;
        String codigoAutorizacao;
        StatusTransacao status;
        String eventType;

        switch (resultado) {
            case ResultadoAutorizacao.Autorizado autorizado -> {
                nsu = autorizado.nsu();
                codigoAutorizacao = autorizado.codigoAutorizacao();
                status = StatusTransacao.AUTORIZADO;
                eventType = "PAGAMENTO_AUTORIZADO";
            }
            case ResultadoAutorizacao.Negado negado -> {
                nsu = negado.nsu();
                codigoAutorizacao = null;
                status = StatusTransacao.NEGADO;
                eventType = "PAGAMENTO_NEGADO";
            }
        }

        Transacao transacao = Transacao.builder()
                .id(txReq.id())
                .cartao(cartaoMascarado)
                .valor(valor.setScale(2, RoundingMode.HALF_UP))
                .dataHora(txReq.descricao().dataHora())
                .estabelecimento(txReq.descricao().estabelecimento())
                .nsu(nsu)
                .codigoAutorizacao(codigoAutorizacao)
                .status(status)
                .tipoPagamento(txReq.formaPagamento().tipo())
                .parcelas(parcelas)
                .build();

        Transacao salva;
        try {
            salva = transacaoRepository.saveAndFlush(transacao);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateTransacaoIdException(txReq.id());
        }
        outboxService.registrarEvento(salva, eventType);

        PagamentoResponse response = TransacaoMapper.toResponse(salva);
        idempotencyService.markCompleted(scopedKey, HttpStatus.CREATED.value(), response);

        return new ExecutionResult<>(HttpStatus.CREATED.value(), response, false);
    }

    @Transactional
    public ExecutionResult<PagamentoResponse> executarEstorno(String id, String scopedKey) {
        Transacao transacao = transacaoRepository.findById(id)
                .orElseThrow(() -> new TransacaoNotFoundException(id));

        if (transacao.jaEstornada()) {
            PagamentoResponse response = TransacaoMapper.toResponse(transacao);
            idempotencyService.markCompleted(scopedKey, HttpStatus.OK.value(), response);
            return new ExecutionResult<>(HttpStatus.OK.value(), response, true);
        }

        if (!transacao.podeEstornar()) {
            throw new BusinessRuleException(
                    "Transacao com status " + transacao.getStatus() + " nao pode ser estornada."
            );
        }

        transacao.cancelar();
        Transacao atualizada = transacaoRepository.saveAndFlush(transacao);
        outboxService.registrarEvento(atualizada, "PAGAMENTO_ESTORNADO");

        PagamentoResponse response = TransacaoMapper.toResponse(atualizada);
        idempotencyService.markCompleted(scopedKey, HttpStatus.OK.value(), response);

        return new ExecutionResult<>(HttpStatus.OK.value(), response, false);
    }
}
