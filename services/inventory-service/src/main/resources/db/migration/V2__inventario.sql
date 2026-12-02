-- Banco "inv": catálogo, mapa, lotes e reservas (documento 2, seção 2.3.1)

CREATE TABLE evento (
    id              UUID PRIMARY KEY,
    organizador_id  UUID         NOT NULL,
    nome            VARCHAR(160) NOT NULL,
    descricao       TEXT,
    local_nome      VARCHAR(160),
    local_cidade    VARCHAR(80)  NOT NULL,
    categoria       VARCHAR(40),
    imagem_url      VARCHAR(400),
    inicio          TIMESTAMPTZ  NOT NULL,
    estado          VARCHAR(12)  NOT NULL CHECK (estado IN ('RASCUNHO','PUBLICADO','ENCERRADO')),
    criado_em       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    versao          BIGINT       NOT NULL DEFAULT 0
);
CREATE INDEX evento_organizador_idx ON evento (organizador_id);
CREATE INDEX evento_publicado_idx ON evento (inicio) WHERE estado = 'PUBLICADO';

CREATE TABLE setor (
    id                    UUID PRIMARY KEY,
    evento_id             UUID        NOT NULL REFERENCES evento (id),
    nome                  VARCHAR(80) NOT NULL,
    tipo                  VARCHAR(10) NOT NULL CHECK (tipo IN ('NUMERADO','PISTA')),
    fileiras              INT         NOT NULL,
    assentos_por_fileira  INT         NOT NULL,
    capacidade            INT         NOT NULL
);
CREATE INDEX setor_evento_idx ON setor (evento_id);

CREATE TABLE assento (
    id          UUID PRIMARY KEY,
    setor_id    UUID        NOT NULL REFERENCES setor (id),
    evento_id   UUID        NOT NULL,
    rotulo      VARCHAR(16) NOT NULL,
    fileira     INT         NOT NULL,
    numero      INT         NOT NULL,
    estado      VARCHAR(12) NOT NULL CHECK (estado IN ('DISPONIVEL','RESERVADO','VENDIDO','BLOQUEADO')),
    reserva_id  UUID,
    versao      BIGINT      NOT NULL DEFAULT 0,
    -- Invariante I1: assento fora de DISPONIVEL sempre aponta para exatamente uma reserva
    CONSTRAINT assento_reserva_coerente CHECK (
        (estado IN ('DISPONIVEL','BLOQUEADO') AND reserva_id IS NULL)
        OR (estado IN ('RESERVADO','VENDIDO') AND reserva_id IS NOT NULL))
);
CREATE INDEX assento_setor_idx ON assento (setor_id, fileira, numero);
CREATE INDEX assento_reserva_idx ON assento (reserva_id) WHERE reserva_id IS NOT NULL;

CREATE TABLE lote (
    id              UUID PRIMARY KEY,
    setor_id        UUID        NOT NULL REFERENCES setor (id),
    evento_id       UUID        NOT NULL,
    nome            VARCHAR(80) NOT NULL,
    preco_centavos  BIGINT      NOT NULL CHECK (preco_centavos > 0),
    quantidade      INT         NOT NULL CHECK (quantidade > 0),
    reservados      INT         NOT NULL DEFAULT 0 CHECK (reservados >= 0),
    vendidos        INT         NOT NULL DEFAULT 0 CHECK (vendidos >= 0),
    vende_de        TIMESTAMPTZ NOT NULL,
    vende_ate       TIMESTAMPTZ NOT NULL,
    encerrado       BOOLEAN     NOT NULL DEFAULT false,
    -- Invariante I6: lote nunca vende acima da quantidade
    CONSTRAINT lote_dentro_da_quantidade CHECK (reservados + vendidos <= quantidade),
    CONSTRAINT lote_janela_valida CHECK (vende_de < vende_ate)
);
CREATE INDEX lote_setor_idx ON lote (setor_id);

CREATE TABLE operador_evento (
    evento_id      UUID         NOT NULL REFERENCES evento (id),
    operador_id    UUID         NOT NULL,
    operador_nome  VARCHAR(160),
    PRIMARY KEY (evento_id, operador_id)
);

CREATE TABLE reserva (
    id            UUID PRIMARY KEY,
    pedido_id     UUID        NOT NULL UNIQUE,
    comprador_id  UUID        NOT NULL,
    evento_id     UUID        NOT NULL,
    estado        VARCHAR(12) NOT NULL CHECK (estado IN ('ATIVA','CONFIRMADA','EXPIRADA','LIBERADA')),
    criada_em     TIMESTAMPTZ NOT NULL,
    expira_em     TIMESTAMPTZ NOT NULL,
    versao        BIGINT      NOT NULL DEFAULT 1
);
CREATE INDEX reserva_ativa_expira_idx ON reserva (expira_em) WHERE estado = 'ATIVA';

CREATE TABLE item_reserva (
    reserva_id      UUID        NOT NULL REFERENCES reserva (id),
    assento_id      UUID        NOT NULL REFERENCES assento (id),
    lote_id         UUID        NOT NULL REFERENCES lote (id),
    preco_centavos  BIGINT      NOT NULL,
    descricao       VARCHAR(120) NOT NULL,
    PRIMARY KEY (reserva_id, assento_id)
);
