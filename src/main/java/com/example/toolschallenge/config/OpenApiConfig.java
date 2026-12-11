package com.example.toolschallenge.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI paymentApiOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("ToolsChallenge — API de Pagamentos (Time Elite)")
                        .description("API RESTful idempotente de pagamentos e estornos de cartao de credito com Transactional Outbox e Apache Kafka.")
                        .version("v1")
                        .contact(new Contact().name("Time Elite - Cartoes de Credito")));
    }
}
