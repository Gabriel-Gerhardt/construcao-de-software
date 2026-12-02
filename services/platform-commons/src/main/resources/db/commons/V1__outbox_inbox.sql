-- Tabelas técnicas compartilhadas por todos os serviços com banco (documento 2, seção 2.7).
-- Cada serviço tem a sua cópia no próprio banco (Database per Service).

-- Transactional Outbox (RNF06, ADR-005)
CREATE TABLE outbox (
    id            BIGSERIAL PRIMARY KEY,
    event_id      UUID        NOT NULL UNIQUE,
    topico        VARCHAR(120) NOT NULL,
    chave         VARCHAR(120) NOT NULL,
    tipo          VARCHAR(80)  NOT NULL,
    payload       JSONB       NOT NULL,
    criado_em     TIMESTAMPTZ NOT NULL DEFAULT now(),
    publicado_em  TIMESTAMPTZ,
    tentativas    INT         NOT NULL DEFAULT 0
);
CREATE INDEX outbox_pendentes_idx ON outbox (id) WHERE publicado_em IS NULL;

-- Inbox: deduplicação no consumo (RNF07)
CREATE TABLE mensagem_processada (
    grupo          VARCHAR(80) NOT NULL,
    event_id       UUID        NOT NULL,
    processado_em  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (grupo, event_id)
);
