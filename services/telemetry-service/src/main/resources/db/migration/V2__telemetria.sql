-- Telemetry Service (banco tel): projeção do catálogo e agregados (documento 2, seção 2.3.4).

CREATE TABLE evento_tel (
    evento_id       UUID PRIMARY KEY,
    organizador_id  UUID,
    nome            VARCHAR(200) NOT NULL,
    inicio          TIMESTAMPTZ,
    capacidade      INT NOT NULL DEFAULT 0,
    estado          VARCHAR(12) NOT NULL
);
CREATE INDEX ix_evento_tel_org ON evento_tel (organizador_id);

CREATE TABLE lote_tel (
    lote_id     UUID PRIMARY KEY,
    evento_id   UUID NOT NULL,
    nome        VARCHAR(200) NOT NULL,
    quantidade  INT NOT NULL DEFAULT 0
);
CREATE INDEX ix_lote_tel_evento ON lote_tel (evento_id);

-- Agregado por evento e minuto (AGREGADO_TELEMETRIA).
CREATE TABLE agregado_telemetria (
    evento_id         UUID NOT NULL,
    minuto            TIMESTAMPTZ NOT NULL,
    visualizacoes     INT NOT NULL DEFAULT 0,
    checkouts         INT NOT NULL DEFAULT 0,
    reservas          INT NOT NULL DEFAULT 0,
    pagos             INT NOT NULL DEFAULT 0,
    ingressos         INT NOT NULL DEFAULT 0,
    expirados         INT NOT NULL DEFAULT 0,
    liberadas         INT NOT NULL DEFAULT 0,
    checkins          INT NOT NULL DEFAULT 0,
    receita_centavos  BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (evento_id, minuto)
);

CREATE TABLE venda_lote (
    evento_id         UUID NOT NULL,
    lote_id           UUID NOT NULL,
    vendidos          INT NOT NULL DEFAULT 0,
    receita_centavos  BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (evento_id, lote_id)
);

CREATE TABLE contador_conta (
    tipo        VARCHAR(40) PRIMARY KEY,
    quantidade  BIGINT NOT NULL DEFAULT 0
);
