package com.example.toolschallenge;

import com.example.toolschallenge.domain.model.OutboxStatus;
import com.example.toolschallenge.infrastructure.persistence.IdempotencyRepository;
import com.example.toolschallenge.infrastructure.persistence.OutboxEventRepository;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
class PagamentoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TransacaoRepository transacaoRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private IdempotencyRepository idempotencyRepository;

    @BeforeEach
    void cleanDb() {
        outboxEventRepository.deleteAll();
        idempotencyRepository.deleteAll();
        transacaoRepository.deleteAll();
    }

    @Test
    void deveExecutarFluxoCompletoPagamentoConsultaEEstornoIdempotente() throws Exception {
        String payload = pagamentoJson("100023568900001", "4444********1234", "500.50", "AVISTA", "1");

        // 1. Pagamento inicial
        MvcResult firstResult = mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "idem-pay-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(jsonPath("$.transacao.id").value("100023568900001"))
                .andExpect(jsonPath("$.transacao.descricao.status").value("AUTORIZADO"))
                .andExpect(jsonPath("$.transacao.descricao.nsu").isNotEmpty())
                .andExpect(jsonPath("$.transacao.descricao.codigoAutorizacao").isNotEmpty())
                .andReturn();

        // 2. Replay idempotente com a mesma chave e mesmo payload
        MvcResult replayResult = mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "idem-pay-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andReturn();

        assertThat(replayResult.getResponse().getContentAsString())
                .isEqualTo(firstResult.getResponse().getContentAsString());
        assertThat(transacaoRepository.count()).isEqualTo(1);
        assertThat(outboxEventRepository.count()).isEqualTo(1);
        assertThat(outboxEventRepository.findAll().getFirst().getStatus()).isEqualTo(OutboxStatus.PENDING);

        // 3. Consulta por ID e Todos
        mockMvc.perform(get("/api/v1/pagamentos/100023568900001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transacao.descricao.status").value("AUTORIZADO"));

        mockMvc.perform(get("/api/v1/pagamentos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // 4. Estorno por ID
        mockMvc.perform(post("/api/v1/pagamentos/100023568900001/estorno")
                        .header("Idempotency-Key", "idem-refund-001"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(jsonPath("$.transacao.descricao.status").value("CANCELADO"));

        // 5. Replay do Estorno (mesma chave)
        mockMvc.perform(post("/api/v1/pagamentos/100023568900001/estorno")
                        .header("Idempotency-Key", "idem-refund-001"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.transacao.descricao.status").value("CANCELADO"));

        // 6. Consulta do Estorno por ID
        mockMvc.perform(get("/api/v1/pagamentos/100023568900001/estorno"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transacao.descricao.status").value("CANCELADO"));

        // Apenas 2 eventos Outbox (1 pagamento + 1 estorno)
        assertThat(outboxEventRepository.count()).isEqualTo(2);
    }

    @Test
    void deveNegarPagamentoAcimaDoLimiteERecusarEstorno() throws Exception {
        String payload = pagamentoJson("100023568900099", "4444111122223333", "25000.00", "PARCELADO EMISSOR", "10");

        mockMvc.perform(post("/api/v1/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transacao.cartao").value("4444********3333"))
                .andExpect(jsonPath("$.transacao.descricao.status").value("NEGADO"))
                .andExpect(jsonPath("$.transacao.descricao.codigoAutorizacao").doesNotExist())
                .andExpect(jsonPath("$.transacao.formaPagamento.tipo").value("PARCELADO EMISSOR"))
                .andExpect(jsonPath("$.transacao.formaPagamento.parcelas").value("10"));

        mockMvc.perform(post("/api/v1/pagamentos/100023568900099/estorno"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void deveRejeitarPayloadDivergenteComMesmaChaveIdempotencia() throws Exception {
        String payload1 = pagamentoJson("100023568900010", "4444********1234", "100.00", "AVISTA", "1");
        String payload2 = pagamentoJson("100023568900010", "4444********1234", "200.00", "AVISTA", "1");

        mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "same-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload1))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "same-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload2))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void deveRejeitarIdDuplicadoComOutraChaveIdempotencia() throws Exception {
        String payload = pagamentoJson("100023568900020", "4444********1234", "100.00", "AVISTA", "1");

        mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "key-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "key-b")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict());
    }

    @Test
    void deveValidarRegrasDeParcelamento() throws Exception {
        String avistaCom2Parcelas = pagamentoJson("100023568900030", "4444********1234", "100.00", "AVISTA", "2");

        mockMvc.perform(post("/api/v1/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(avistaCom2Parcelas))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void deveGarantirIdempotenciaSobConcorrenciaSimultanea() throws Exception {
        int threads = 8;
        String payload = pagamentoJson("100023568900777", "4444********1234", "150.00", "AVISTA", "1");
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        List<Integer> statusCodes = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Integer> task = () -> {
                    ready.countDown();
                    start.await();
                    MvcResult res = mockMvc.perform(post("/api/v1/pagamentos")
                                    .header("Idempotency-Key", "concurrent-key-777")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn();
                    return res.getResponse().getStatus();
                };
                futures.add(pool.submit(task));
            }
            ready.await();
            start.countDown();
            for (Future<Integer> f : futures) {
                statusCodes.add(f.get());
            }
        }

        assertThat(statusCodes).contains(201);
        assertThat(statusCodes).allMatch(code -> code == 201 || code == 409);
        assertThat(transacaoRepository.count()).isEqualTo(1);
        assertThat(outboxEventRepository.count()).isEqualTo(1);
    }

    private String pagamentoJson(String id, String cartao, String valor, String tipo, String parcelas) {
        return """
                {
                  "transacao": {
                    "cartao": "%s",
                    "id": "%s",
                    "descricao": {
                      "valor": "%s",
                      "dataHora": "01/05/2021 18:30:00",
                      "estabelecimento": "PetShop Mundo cão"
                    },
                    "formaPagamento": {
                      "tipo": "%s",
                      "parcelas": "%s"
                    }
                  }
                }
                """.formatted(cartao, id, valor, tipo, parcelas);
    }
}
