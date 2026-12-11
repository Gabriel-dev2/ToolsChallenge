package com.example.toolschallenge;

import com.example.toolschallenge.domain.model.OutboxEvent;
import com.example.toolschallenge.domain.model.OutboxStatus;
import com.example.toolschallenge.infrastructure.messaging.OutboxRelayScheduler;
import com.example.toolschallenge.infrastructure.messaging.PaymentEventConsumer;
import com.example.toolschallenge.infrastructure.persistence.IdempotencyRepository;
import com.example.toolschallenge.infrastructure.persistence.OutboxEventRepository;
import com.example.toolschallenge.infrastructure.persistence.ProcessedEventRepository;
import com.example.toolschallenge.infrastructure.persistence.TransacaoRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@EmbeddedKafka(partitions = 1, topics = {"pagamentos.eventos", "pagamentos.eventos.dlt"})
@TestPropertySource(properties = {
        "app.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "app.outbox.relay-delay-ms=60000"
})
class KafkaOutboxIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxRelayScheduler outboxRelayScheduler;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private TransacaoRepository transacaoRepository;

    @Autowired
    private IdempotencyRepository idempotencyRepository;

    @Autowired
    private PaymentEventConsumer paymentEventConsumer;

    @BeforeEach
    void cleanDb() {
        processedEventRepository.deleteAll();
        outboxEventRepository.deleteAll();
        idempotencyRepository.deleteAll();
        transacaoRepository.deleteAll();
    }

    @Test
    void devePublicarNoKafkaEConsumirDeFormaIdempotente() throws Exception {
        String requestBody = """
                {
                  "transacao": {
                    "cartao": "4444********1234",
                    "id": "100023568900555",
                    "descricao": {
                      "valor": "50.00",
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
                        .header("Idempotency-Key", "kafka-key-555")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated());

        // Executa o relay Outbox -> Kafka
        outboxRelayScheduler.relayPendingEvents();

        OutboxEvent event = outboxEventRepository.findAll().getFirst();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.SENT);

        // Aguarda consumidor Kafka processar e registrar em processed_event
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(processedEventRepository.count()).isEqualTo(1)
        );

        // Simula entrega duplicada (at-least-once) do mesmo evento no consumidor
        AtomicInteger ackCount = new AtomicInteger();
        Acknowledgment manualAck = ackCount::incrementAndGet;
        ConsumerRecord<String, String> duplicateRecord = new ConsumerRecord<>(
                "pagamentos.eventos",
                0,
                0L,
                event.getAggregateId(),
                event.getPayload()
        );

        paymentEventConsumer.onPaymentEvent(duplicateRecord, manualAck);

        assertThat(ackCount.get()).isEqualTo(1);
        assertThat(processedEventRepository.count()).isEqualTo(1);
    }
}
