package com.example.toolschallenge.web.controller;

import com.example.toolschallenge.application.service.EstornoService;
import com.example.toolschallenge.application.service.ExecutionResult;
import com.example.toolschallenge.application.service.PagamentoService;
import com.example.toolschallenge.web.dto.PagamentoRequest;
import com.example.toolschallenge.web.dto.PagamentoResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/pagamentos")
@RequiredArgsConstructor
@Tag(name = "Pagamentos", description = "Operacoes de pagamento, estorno e consulta de transacoes")
public class PagamentoController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String HEADER_IDEMPOTENT_REPLAY = "X-Idempotent-Replay";

    private final PagamentoService pagamentoService;
    private final EstornoService estornoService;

    @PostMapping
    @Operation(summary = "Realizar pagamento", description = "Processa um pagamento de forma idempotente e registra evento na fila Kafka via Outbox.")
    public ResponseEntity<PagamentoResponse> pagar(
            @Parameter(description = "Chave idempotente opcional (ex: UUID v4). Quando omitida, o id da transacao atua como chave natural.")
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody PagamentoRequest request
    ) {
        ExecutionResult<PagamentoResponse> result = pagamentoService.processarPagamento(request, idempotencyKey);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(result.body().transacao().id())
                .toUri();

        return ResponseEntity.status(result.httpStatus())
                .location(location)
                .header(HEADER_IDEMPOTENT_REPLAY, String.valueOf(result.idempotentReplay()))
                .body(result.body());
    }

    @PostMapping("/{id}/estorno")
    @Operation(summary = "Realizar estorno por ID", description = "Cancela uma transacao autorizada de forma idempotente, retornando status CANCELADO.")
    public ResponseEntity<PagamentoResponse> estornar(
            @PathVariable String id,
            @Parameter(description = "Chave idempotente opcional para o estorno.")
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey
    ) {
        ExecutionResult<PagamentoResponse> result = estornoService.estornar(id, idempotencyKey);
        return ResponseEntity.status(result.httpStatus())
                .header(HEADER_IDEMPOTENT_REPLAY, String.valueOf(result.idempotentReplay()))
                .body(result.body());
    }

    @GetMapping("/{id}/estorno")
    @Operation(summary = "Consultar estorno por ID", description = "Retorna o comprovante de estorno caso a transacao esteja com status CANCELADO.")
    public ResponseEntity<PagamentoResponse> consultarEstorno(@PathVariable String id) {
        return ResponseEntity.ok(estornoService.consultarEstornoPorId(id));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar pagamento por ID")
    public ResponseEntity<PagamentoResponse> consultarPorId(@PathVariable String id) {
        return ResponseEntity.ok(pagamentoService.consultarPorId(id));
    }

    @GetMapping
    @Operation(summary = "Consultar todos os pagamentos")
    public ResponseEntity<List<PagamentoResponse>> consultarTodos() {
        return ResponseEntity.ok(pagamentoService.consultarTodos());
    }
}
