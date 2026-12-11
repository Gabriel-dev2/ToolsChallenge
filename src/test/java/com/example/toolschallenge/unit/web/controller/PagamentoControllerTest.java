package com.example.toolschallenge.web.controller;

import com.example.toolschallenge.application.service.EstornoService;
import com.example.toolschallenge.application.service.ExecutionResult;
import com.example.toolschallenge.application.service.PagamentoService;
import com.example.toolschallenge.config.SecurityConfig;
import com.example.toolschallenge.domain.model.StatusTransacao;
import com.example.toolschallenge.domain.model.TipoPagamento;
import com.example.toolschallenge.web.dto.DescricaoResponse;
import com.example.toolschallenge.web.dto.FormaPagamentoDTO;
import com.example.toolschallenge.web.dto.PagamentoResponse;
import com.example.toolschallenge.web.dto.TransacaoResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PagamentoController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
@ActiveProfiles("dev")
class PagamentoControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PagamentoService pagamentoService;

    @MockitoBean
    private EstornoService estornoService;

    @Test
    void deveSerializarPagamentoConformeContratoJson() throws Exception {
        PagamentoResponse response = new PagamentoResponse(new TransacaoResponse(
                "4444********1234",
                "100023568900001",
                new DescricaoResponse(
                        "500.50",
                        LocalDateTime.of(2021, 5, 1, 18, 30, 0),
                        "PetShop Mundo cão",
                        "1234567890",
                        "147258369",
                        StatusTransacao.AUTORIZADO
                ),
                new FormaPagamentoDTO(TipoPagamento.AVISTA, "1")
        ));

        when(pagamentoService.processarPagamento(any(), eq("key-123")))
                .thenReturn(new ExecutionResult<>(201, response, false));

        String requestBody = """
                {
                  "transacao": {
                    "cartao": "4444********1234",
                    "id": "100023568900001",
                    "descricao": {
                      "valor": "500.50",
                      "dataHora": "01/05/2021 18:30:00",
                      "estabelecimento": "PetShop Mundo cão"
                    },
                    "formaPagamento": {
                      "tipo": "AVISTA",
                      "parcelas": "1"
                    }
                  }
                }
                """;

        mockMvc.perform(post("/api/v1/pagamentos")
                        .header("Idempotency-Key", "key-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(jsonPath("$.transacao.cartao").value("4444********1234"))
                .andExpect(jsonPath("$.transacao.id").value("100023568900001"))
                .andExpect(jsonPath("$.transacao.descricao.valor").value("500.50"))
                .andExpect(jsonPath("$.transacao.descricao.dataHora").value("01/05/2021 18:30:00"))
                .andExpect(jsonPath("$.transacao.descricao.estabelecimento").value("PetShop Mundo cão"))
                .andExpect(jsonPath("$.transacao.descricao.nsu").value("1234567890"))
                .andExpect(jsonPath("$.transacao.descricao.codigoAutorizacao").value("147258369"))
                .andExpect(jsonPath("$.transacao.descricao.status").value("AUTORIZADO"))
                .andExpect(jsonPath("$.transacao.formaPagamento.tipo").value("AVISTA"))
                .andExpect(jsonPath("$.transacao.formaPagamento.parcelas").value("1"));
    }

    @Test
    void deveAceitarParceladoLojaComEspacoNoJson() throws Exception {
        PagamentoResponse response = new PagamentoResponse(new TransacaoResponse(
                "4444********1234",
                "100023568900002",
                new DescricaoResponse(
                        "300.00",
                        LocalDateTime.of(2021, 5, 1, 18, 30, 0),
                        "PetShop Mundo cão",
                        "1234567890",
                        "147258369",
                        StatusTransacao.AUTORIZADO
                ),
                new FormaPagamentoDTO(TipoPagamento.PARCELADO_LOJA, "3")
        ));

        when(pagamentoService.processarPagamento(any(), any()))
                .thenReturn(new ExecutionResult<>(201, response, false));

        String requestBody = """
                {
                  "transacao": {
                    "cartao": "4444********1234",
                    "id": "100023568900002",
                    "descricao": {
                      "valor": "300.00",
                      "dataHora": "01/05/2021 18:30:00",
                      "estabelecimento": "PetShop Mundo cão"
                    },
                    "formaPagamento": {
                      "tipo": "PARCELADO LOJA",
                      "parcelas": "3"
                    }
                  }
                }
                """;

        mockMvc.perform(post("/api/v1/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transacao.formaPagamento.tipo").value("PARCELADO LOJA"))
                .andExpect(jsonPath("$.transacao.formaPagamento.parcelas").value("3"));
    }

    @Test
    void deveRetornar400QuandoCamposObrigatoriosFaltarem() throws Exception {
        mockMvc.perform(post("/api/v1/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transacao\": {}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isMap());
    }
}
