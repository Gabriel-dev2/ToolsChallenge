CREATE TABLE transacao (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    cartao VARCHAR(32) NOT NULL,
    valor DECIMAL(19, 2) NOT NULL,
    data_hora TIMESTAMP NOT NULL,
    estabelecimento VARCHAR(120) NOT NULL,
    nsu VARCHAR(20),
    codigo_autorizacao VARCHAR(20),
    status VARCHAR(20) NOT NULL,
    tipo_pagamento VARCHAR(30) NOT NULL,
    parcelas INT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE INDEX idx_transacao_status ON transacao (status);

CREATE TABLE idempotency_record (
    idempotency_key VARCHAR(128) NOT NULL PRIMARY KEY,
    operation VARCHAR(32) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    http_status INT,
    response_body VARCHAR(16384),
    created_at TIMESTAMP NOT NULL,
    expires_at TIMESTAMP NOT NULL
);

CREATE TABLE outbox_event (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    topic VARCHAR(128) NOT NULL,
    payload VARCHAR(16384) NOT NULL,
    status VARCHAR(20) NOT NULL,
    retry_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    published_at TIMESTAMP
);

CREATE INDEX idx_outbox_status_created ON outbox_event (status, created_at);

CREATE TABLE processed_event (
    event_id VARCHAR(36) NOT NULL,
    consumer_group VARCHAR(64) NOT NULL,
    processed_at TIMESTAMP NOT NULL,
    PRIMARY KEY (event_id, consumer_group)
);
