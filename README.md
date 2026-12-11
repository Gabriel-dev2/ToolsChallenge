# ToolsChallenge — API de Pagamentos (Time Elite)

API RESTful para processamento idempotente de **pagamentos**, **estornos** e **consultas** de transações de cartão de crédito. Desenvolvida com **Java 25** e **Spring Boot 4.2.0**, utiliza persistência relacional, o padrão **Transactional Outbox** e **Apache Kafka** para publicação assíncrona de eventos.

---

## 1. Objetivo do projeto

O projeto simula parte do núcleo transacional de uma plataforma de cartões, com foco em confiabilidade, consistência e processamento seguro de retentativas.

Os principais objetivos são:

- Evitar a execução duplicada de pagamentos e estornos em retentativas HTTP ou requisições concorrentes.
- Garantir a unicidade do identificador da transação (`transacao.id`).
- Reproduzir a resposta original quando uma mesma chave idempotente é reutilizada com o mesmo conteúdo.
- Identificar o uso da mesma chave com payload diferente.
- Mascarar o número do cartão antes da persistência e da resposta da API.
- Persistir a transação, o resultado idempotente e o evento Outbox na mesma transação de negócio.
- Publicar eventos no Kafka de forma assíncrona e deduplicar mensagens no consumidor.
- Encaminhar mensagens que não puderem ser processadas após as tentativas configuradas para um Dead Letter Topic (DLT).

> O mascaramento reduz a exposição do número do cartão, mas, isoladamente, não representa certificação ou conformidade integral com PCI-DSS.

## 2. Stack tecnológica

| Tecnologia | Utilização |
|---|---|
| Java 25 | Linguagem e runtime |
| Spring Boot 4.2.0 | Inicialização e composição da aplicação |
| Spring WebMVC | API REST |
| Spring Validation | Validação dos contratos de entrada |
| Spring Data JPA / Hibernate | Persistência relacional |
| H2 | Banco em memória no perfil `dev` |
| Flyway | Versionamento e aplicação do schema |
| Apache Kafka 3.9.0 (KRaft) | Mensageria |
| Spring Kafka | Produção e consumo de eventos |
| Spring Security | Regras de acesso por perfil |
| SpringDoc OpenAPI 3.2.1 | Documentação da API |
| Maven 3.9 / Maven Wrapper | Build e dependências |
| Mise | Gerenciamento das versões do Java e Maven |
| Docker Compose | Execução local do Kafka |

O projeto também habilita **Virtual Threads** pela configuração `spring.threads.virtual.enabled`. A implementação utiliza recursos modernos da linguagem, como records, sealed interfaces e pattern matching.

---

## 3. Arquitetura

### 3.1. Visão geral

```mermaid
flowchart LR
    C[Cliente / Adquirente] -->|HTTP| API[PagamentoController]
    API --> APP[Serviços de aplicação]
    APP --> DB[(Banco relacional)]
    APP -->|Transação de negócio| TX[Transacao + IdempotencyRecord + OutboxEvent]
    TX --> DB
    RELAY[OutboxRelayScheduler] -->|Busca eventos PENDING| DB
    RELAY -->|Publica com key = aggregate_id| K[(Kafka)]
    K -->|pagamentos.eventos| CON[PaymentEventConsumer]
    CON -->|Deduplicação| PE[(processed_event)]
    K -.->|Falhas após tentativas| DLT[(pagamentos.eventos.dlt)]
```

O fluxo de mensageria não publica diretamente no Kafka dentro da operação HTTP. Primeiro, a aplicação grava o evento na tabela `outbox_event` junto com a alteração de negócio. Um processo agendado consulta os eventos pendentes e os publica posteriormente.

### 3.2. Idempotência em três camadas

A solução combina idempotência na entrada HTTP, atomicidade na persistência e deduplicação no consumidor Kafka.

```mermaid
sequenceDiagram
    autonumber
    participant Cliente
    participant API as Controller / Services
    participant IDEM as IdempotencyService
    participant DB as Banco relacional
    participant Kafka
    participant Consumer as PaymentEventConsumer

    Cliente->>API: POST + Idempotency-Key + payload
    API->>IDEM: acquireOrReplay()
    IDEM->>DB: Insere IN_PROGRESS (REQUIRES_NEW)

    alt Chave concluída e payload igual
        DB-->>IDEM: Registro COMPLETED
        IDEM-->>API: Resposta armazenada
        API-->>Cliente: Resposta original + X-Idempotent-Replay: true
    else Chave reutilizada com payload diferente
        IDEM-->>API: IdempotencyConflictException
        API-->>Cliente: 422 Unprocessable Content
    else Chave ainda em processamento
        IDEM-->>API: IdempotencyInProgressException
        API-->>Cliente: 409 Conflict
    else Nova chave
        IDEM-->>API: Aquisição concedida
        API->>DB: Transacao + COMPLETED + Outbox PENDING
        Note over API,DB: Uma única transação de negócio
        API-->>Cliente: Resposta + X-Idempotent-Replay: false
        DB-->>Kafka: Relay publica evento posteriormente
        Kafka->>Consumer: Entrega (at-least-once)
        Consumer->>DB: Registra (event_id, consumer_group)
        alt Evento já processado
            Consumer-->>Kafka: Confirma e ignora duplicata
        else Primeiro processamento
            Consumer-->>Kafka: Confirma após registrar
        end
    end
```

#### Camada 1 — Borda HTTP (`IdempotencyService` e `IdempotencyStore`)

1. A API aceita o header opcional `Idempotency-Key` e calcula o hash SHA-256 do payload serializado.
2. As chaves são escopadas por operação:
   - Pagamento com header: `PAY:<Idempotency-Key>`.
   - Pagamento sem header: `PAY:TX:<transacao.id>`.
   - Estorno com header: `REFUND:<transacao.id>:<Idempotency-Key>`.
   - Estorno sem header: `REFUND:TX:<transacao.id>`.
3. O registro `IN_PROGRESS` é inserido em uma transação independente (`REQUIRES_NEW`). A chave primária da tabela impede duas aquisições simultâneas da mesma chave.
4. Se a chave já existir:
   - **Mesmo hash e status `COMPLETED`:** a API reproduz o status HTTP e o corpo armazenados, indicando `X-Idempotent-Replay: true`.
   - **Hash diferente:** retorna `422 Unprocessable Content`.
   - **Ainda `IN_PROGRESS`:** retorna `409 Conflict`.
5. O prazo de expiração padrão é de 24 horas (`app.idempotency.ttl-hours`). Quando uma nova requisição encontra uma chave expirada, o registro é substituído por um novo `IN_PROGRESS`.
6. Se o processamento de negócio falhar, a aplicação remove o registro que ainda estiver `IN_PROGRESS`, permitindo uma nova tentativa.

#### Camada 2 — Persistência atômica e Transactional Outbox

A operação de negócio grava, na mesma transação:

- A entidade `Transacao`.
- A conclusão do registro de idempotência (`IdempotencyRecord`, status `COMPLETED` e resposta HTTP armazenada).
- O evento correspondente na Outbox (`OutboxEvent`, status `PENDING`).

Isso evita o *dual-write* entre banco de dados e Kafka: a aplicação confirma no banco a alteração de negócio e a intenção de publicar o evento. A publicação efetiva acontece depois, pelo `OutboxRelayScheduler`.

O relay:

- Consulta até 50 eventos `PENDING`, ordenados por `created_at`.
- Publica no tópico configurado usando `aggregate_id` como chave Kafka.
- Adiciona os headers `event-id` e `event-type`.
- Marca o evento como `SENT` após confirmação do envio.
- Incrementa `retry_count` em caso de falha e marca como `FAILED` após 5 tentativas (valor padrão de `app.outbox.max-retries`).

O uso do ID da transação como chave direciona eventos da mesma transação à mesma partição Kafka. Isso permite que o broker preserve a ordem de chegada naquela partição; não constitui, por si só, garantia global de ordenação entre múltiplas instâncias concorrentes do relay.

#### Camada 3 — Consumidor idempotente e DLT

O `PaymentEventConsumer` registra a combinação `(event_id, consumer_group)` na tabela `processed_event`. A chave primária composta evita que o mesmo evento seja registrado novamente pelo mesmo grupo consumidor.

- O consumidor verifica se o evento já foi processado.
- Se for novo, grava o registro de deduplicação e realiza o log para auditoria/conciliação.
- O offset é confirmado manualmente (`MANUAL_IMMEDIATE`) após a verificação/registro.
- O listener possui tratamento de erro com duas retentativas após a tentativa inicial; falhas não recuperadas são encaminhadas para `pagamentos.eventos.dlt`.

**Escopo atual do consumidor:** ele registra o evento para auditoria/conciliação e controla a deduplicação. Não executa uma segunda operação financeira.

---

## 4. Modelagem de dados

O schema é criado pelo Flyway a partir de `src/main/resources/db/migration/V1__create_payment_schema.sql`.

```mermaid
erDiagram
    TRANSACAO {
        varchar id PK
        varchar cartao
        decimal valor
        timestamp data_hora
        varchar estabelecimento
        varchar nsu
        varchar codigo_autorizacao
        varchar status
        varchar tipo_pagamento
        int parcelas
        bigint version
        timestamp created_at
        timestamp updated_at
    }

    IDEMPOTENCY_RECORD {
        varchar idempotency_key PK
        varchar operation
        varchar request_hash
        varchar status
        int http_status
        varchar response_body
        timestamp created_at
        timestamp expires_at
    }

    OUTBOX_EVENT {
        varchar id PK
        varchar aggregate_id
        varchar event_type
        varchar topic
        varchar payload
        varchar status
        int retry_count
        timestamp created_at
        timestamp published_at
    }

    PROCESSED_EVENT {
        varchar event_id PK
        varchar consumer_group PK
        timestamp processed_at
    }

    TRANSACAO ||--o{ OUTBOX_EVENT : "referencia logica por aggregate_id"
```

| Tabela | Finalidade |
|---|---|
| `transacao` | Estado do pagamento: cartão mascarado, valor, data/hora, estabelecimento, NSU, código de autorização, status, tipo de pagamento e parcelas. A coluna `version` é utilizada pelo controle otimista do JPA. |
| `idempotency_record` | Chave escopada, operação, hash do payload, status do processamento, status HTTP e corpo da resposta armazenada, além das datas de criação e expiração. |
| `outbox_event` | Evento a publicar, ID da transação associada (`aggregate_id`), tipo, tópico, payload, status, contador de tentativas e data de publicação. |
| `processed_event` | Deduplicação por grupo consumidor, usando a chave composta `(event_id, consumer_group)`. |

**Relacionamento:** `outbox_event.aggregate_id` referencia logicamente `transacao.id`, mas a migration não declara uma foreign key entre essas tabelas. `idempotency_record` também não possui foreign key para `transacao`.

### Estados utilizados

- **Idempotência:** `IN_PROGRESS` e `COMPLETED`.
- **Outbox:** `PENDING`, `SENT` e `FAILED`.
- **Transação:** `AUTORIZADO`, `NEGADO` e `CANCELADO` (estorno).

---

## 5. Regras de negócio

### Pagamentos

- O valor da transação deve ser maior que zero.
- O valor é persistido com duas casas decimais.
- `AVISTA` exige exatamente uma parcela.
- `PARCELADO LOJA` e `PARCELADO EMISSOR` aceitam de 2 a 24 parcelas.
- O ID da transação é único. Uma tentativa de cadastrar um ID já existente resulta em conflito.
- O número do cartão é mascarado antes de ser persistido e retornado. Quando o PAN é recebido sem máscara e possui pelo menos oito caracteres, são mantidos os quatro primeiros e os quatro últimos dígitos.

### Autorização simulada

O `AuthorizerService` simula uma decisão do emissor:

- Transações com valor superior a `app.authorizer.max-amount` (padrão `10000.00`) são negadas.
- Cartões terminados em `0000` também são negados.
- Nos demais casos, a transação é autorizada.
- O NSU é gerado para os resultados de autorização; o código de autorização é gerado para pagamentos autorizados.

### Estornos

- Somente transações com status `AUTORIZADO` podem ser estornadas.
- O estorno altera o status da transação para `CANCELADO`.
- Uma transação já cancelada retorna seu estado atual em uma nova solicitação de estorno.
- Transações negadas ou em outros estados não podem ser estornadas e resultam em erro de regra de negócio (`422`).

---

## 6. Endpoints da API

Base URL: `http://localhost:8080`

| Operação | Método | Rota | Descrição |
|---|---|---|---|
| Pagamento | `POST` | `/api/v1/pagamentos` | Processa pagamento e retorna `AUTORIZADO` ou `NEGADO`. Aceita `Idempotency-Key`. |
| Estorno | `POST` | `/api/v1/pagamentos/{id}/estorno` | Estorna uma transação autorizada de forma idempotente. |
| Consultar estorno | `GET` | `/api/v1/pagamentos/{id}/estorno` | Retorna a transação se estiver `CANCELADO`. |
| Consultar por ID | `GET` | `/api/v1/pagamentos/{id}` | Consulta uma transação pelo identificador. |
| Consultar todos | `GET` | `/api/v1/pagamentos` | Lista as transações cadastradas. |

### Exemplo: realizar pagamento

```bash
curl -i -X POST http://localhost:8080/api/v1/pagamentos \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: pagamento-001" \
  -d '{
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
  }'
```

O header `Idempotency-Key` é opcional. Quando omitido, o ID da transação é utilizado como chave natural, com escopo de pagamento.

Para testar o replay, repita a mesma chamada com a mesma chave e o mesmo payload. A primeira execução retorna `X-Idempotent-Replay: false`; a reprodução da resposta armazenada retorna `X-Idempotent-Replay: true`.

### Exemplo: realizar estorno

```bash
curl -i -X POST \
  http://localhost:8080/api/v1/pagamentos/100023568900001/estorno \
  -H "Idempotency-Key: estorno-001"
```

A chave de estorno é escopada pelo ID da transação. Se o header for omitido, a chave natural será baseada no ID.

### Exemplos: consultas

```bash
# Consultar uma transação
curl http://localhost:8080/api/v1/pagamentos/100023568900001

# Listar transações
curl http://localhost:8080/api/v1/pagamentos

# Consultar o comprovante de estorno
curl http://localhost:8080/api/v1/pagamentos/100023568900001/estorno
```

---

## 7. Como executar

### Pré-requisitos

- JDK 25.
- Docker com Docker Compose, para executar o Kafka localmente.
- Git, caso vá clonar o repositório.

O projeto contém `mise.toml` e Maven Wrapper (`mvnw` / `mvnw.cmd`). Assim, não é necessário manter uma instalação global do Maven quando o Wrapper for utilizado.

### 7.1. Clonar e acessar o projeto

```bash
git clone <URL_DO_REPOSITORIO>
cd toolschallenge
```

### 7.2. Instalar as ferramentas com Mise (recomendado)

O arquivo `mise.toml` declara Java 25 e Maven 3.9, além de tarefas para build, testes e execução.

```bash
mise install
```

Se o Mise estiver ativado no shell, as versões declaradas no projeto serão selecionadas automaticamente. Consulte a documentação oficial para instalar e ativar o Mise: https://mise.jdx.dev/getting-started.html

Tarefas disponíveis:

```bash
mise run build
mise run test
mise run run
```

### 7.3. Alternativa: Maven Wrapper

Linux/macOS:

```bash
./mvnw clean package
./mvnw test
./mvnw spring-boot:run
```

Windows PowerShell:

```powershell
.\mvnw.cmd clean package
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

### 7.4. Iniciar o Kafka local

A configuração padrão mantém `app.kafka.enabled=true`. Para executar o fluxo completo de publicação e consumo, inicie o broker antes da aplicação:

```bash
docker compose up -d
```

O `docker-compose.yml` utiliza Apache Kafka 3.9.0 em modo KRaft e disponibiliza o broker em `localhost:9092`.

Para verificar os containers:

```bash
docker compose ps
```

Para encerrar o Kafka:

```bash
docker compose down
```

### 7.5. Executar sem Kafka

Se o objetivo for executar apenas a API, sem publicação e consumo de eventos, desabilite a integração Kafka.

Linux/macOS:

```bash
APP_KAFKA_ENABLED=false ./mvnw spring-boot:run
```

Windows PowerShell:

```powershell
$env:APP_KAFKA_ENABLED="false"
.\mvnw.cmd spring-boot:run
```

### 7.6. Perfil e banco de dados

O perfil padrão é `dev`, definido em `application.yaml`. Nesse perfil, a aplicação utiliza H2 em memória com a URL:

```text
jdbc:h2:mem:toolschallenge;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE
```

O Flyway aplica automaticamente a migration na inicialização. Como o banco é em memória, os dados são perdidos quando a JVM termina.

---

## 8. Documentação e inspeção local

Com a aplicação em execução:

| Recurso | URL |
|---|---|
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |
| H2 Console | http://localhost:8080/h2-console |

### Acessar o H2 Console

Use os seguintes dados:

| Campo | Valor |
|---|---|
| JDBC URL | `jdbc:h2:mem:toolschallenge` |
| User Name | `sa` |
| Password | vazio |

Consultas úteis:

```sql
-- Listar tabelas
SHOW TABLES;

-- Consultar pagamentos
SELECT * FROM TRANSACAO;

-- Consultar registros de idempotência
SELECT * FROM IDEMPOTENCY_RECORD;

-- Consultar eventos aguardando ou já publicados
SELECT * FROM OUTBOX_EVENT;

-- Consultar eventos processados pelo consumidor
SELECT * FROM PROCESSED_EVENT;
```

---

## 9. Testes automatizados

Execute todos os testes com:

```bash
./mvnw test
```

Ou, utilizando Mise:

```bash
mise run test
```

A suíte contém testes de contexto, controller/contrato HTTP, integração de pagamentos e estornos, idempotência e concorrência, integração Outbox/Kafka e segurança do perfil não-`dev`.

Os testes de integração Kafka utilizam `@EmbeddedKafka`; portanto, não dependem do broker iniciado pelo Docker Compose.

---

## 10. Configurações principais

As configurações podem ser ajustadas por propriedades Spring ou pelas variáveis de ambiente indicadas abaixo.

| Propriedade / variável | Padrão | Descrição |
|---|---|---|
| `APP_KAFKA_ENABLED` | `true` | Habilita integração Kafka, relay e consumidor |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Endereço do broker Kafka |
| `APP_KAFKA_TOPIC` | `pagamentos.eventos` | Tópico principal de eventos |
| `APP_KAFKA_DLT_TOPIC` | `pagamentos.eventos.dlt` | Dead Letter Topic |
| `KAFKA_CONSUMER_GROUP` | `payment-audit-group` | Grupo consumidor |
| `APP_OUTBOX_RELAY_DELAY_MS` | `1000` | Intervalo entre execuções do relay |
| `APP_AUTHORIZER_MAX_AMOUNT` | `10000.00` | Limite máximo simulado para autorização |
| `app.idempotency.ttl-hours` | `24` | Validade da chave idempotente em horas |
| `app.outbox.max-retries` | `5` | Número máximo de tentativas de publicação da Outbox |

---

## 11. Segurança

- No perfil `dev`, as rotas `/api/**`, Swagger UI, OpenAPI, H2 Console e `/error` ficam liberadas para facilitar o desenvolvimento local.
- Fora do perfil `dev`, as rotas `/api/**` exigem autenticação HTTP Basic.
- Swagger/OpenAPI, `/actuator/health` e `/error` são liberados na configuração fora de `dev`.
- O H2 Console é habilitado apenas na configuração `application-dev.yaml`.

As permissões do perfil `dev` são destinadas ao desenvolvimento local e não devem ser utilizadas como configuração de um ambiente exposto.

---

## 12. Estrutura do projeto

```text
toolschallenge/
├── mise.toml
├── pom.xml
├── mvnw
├── mvnw.cmd
├── docker-compose.yml
└── src/
    ├── main/
    │   ├── java/com/example/toolschallenge/
    │   │   ├── application/service/       # Casos de uso, autorização, idempotência e Outbox
    │   │   ├── config/                    # Kafka, OpenAPI, agendamento e segurança
    │   │   ├── domain/
    │   │   │   ├── exception/             # Exceções de domínio
    │   │   │   └── model/                 # Entidades, enums e modelos de domínio
    │   │   ├── infrastructure/
    │   │   │   ├── messaging/             # Relay, eventos e consumidor Kafka
    │   │   │   └── persistence/           # Repositórios JPA
    │   │   └── web/
    │   │       ├── controller/            # Endpoints REST e tratamento de erros
    │   │       ├── dto/                   # Contratos de entrada e saída
    │   │       └── mapper/                # Conversão e mascaramento do cartão
    │   └── resources/
    │       ├── application.yaml
    │       ├── application-dev.yaml
    │       └── db/migration/              # Migrations Flyway
    └── test/
        └── java/com/example/toolschallenge/ 
            ├── integration # Testes automatizados
            └── unit/
                ├── application/
                ├── domain/
                ├── infrastructure/
                └── web/ 
```

## 13. Observações sobre o escopo

- O autorizador é simulado; não há integração com uma adquirente ou emissor real.
- O Kafka é utilizado para demonstrar publicação e consumo assíncronos.
- O consumidor atual registra eventos para auditoria/conciliação e realiza deduplicação; não efetua liquidação financeira.
- O H2 em memória é adequado para desenvolvimento e demonstração local. Os dados não são persistidos após o encerramento da JVM.

## Execução local com Docker

A API e o Kafka podem ser iniciados juntos pelo Docker Compose. A aplicação usa o perfil `dev` e o banco H2 em memória; não é necessário instalar Java ou Maven na máquina. É necessário ter Docker com o plugin Compose instalado.

```bash
docker compose up --build
```

O primeiro build baixa as imagens e dependências Maven, então pode demorar mais. Nas próximas execuções, o cache do Docker tende a acelerar o processo. A API fica disponível em `http://localhost:8080` e o Kafka em `localhost:9092` para clientes executados diretamente na máquina. Dentro da rede Docker, a API acessa o Kafka pelo endereço `kafka:29092`.

Para executar em segundo plano:

```bash
docker compose up --build -d
```

Para acompanhar os logs da aplicação e do Kafka:

```bash
docker compose logs -f app kafka
```

Para encerrar os serviços:

```bash
docker compose down
```

Para encerrar e também remover os dados persistidos do Kafka:

```bash
docker compose down -v
```

O Dockerfile executa `./mvnw package` durante a construção da imagem, incluindo os testes Maven configurados na fase `test`. A verificação de cobertura do JaCoCo vinculada à fase `verify` pode ser executada separadamente com `./mvnw clean verify`.