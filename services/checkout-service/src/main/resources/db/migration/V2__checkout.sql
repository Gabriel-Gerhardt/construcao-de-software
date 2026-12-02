-- Banco "chk": pedido, itens, pagamentos e idempotência (documento 2, seções 2.3.2 e 2.7)

CREATE TABLE pedido (
    id                  UUID PRIMARY KEY,
    comprador_id        UUID         NOT NULL,
    comprador_nome      VARCHAR(160),
    comprador_email     VARCHAR(200),
    evento_id           UUID         NOT NULL,
    reserva_id          UUID,
    estado              VARCHAR(12)  NOT NULL
        CHECK (estado IN ('CRIADO','RESERVADO','AGUARDANDO','PAGO','EXPIRADO')),
    motivo_expiracao    VARCHAR(20)
        CHECK (motivo_expiracao IN ('TIMEOUT','CANCELADO_USUARIO','FALHA_RESERVA','PAGAMENTO_TARDIO')),
    total_centavos      BIGINT       NOT NULL DEFAULT 0,
    expira_em           TIMESTAMPTZ,
    chave_idempotencia  VARCHAR(128) NOT NULL,
    criado_em           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    atualizado_em       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    versao              BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pedido_chave_unica UNIQUE (comprador_id, chave_idempotencia),
    CONSTRAINT pedido_expirado_tem_motivo CHECK ((estado = 'EXPIRADO') = (motivo_expiracao IS NOT NULL))
);
CREATE INDEX pedido_comprador_idx ON pedido (comprador_id, criado_em DESC);
CREATE INDEX pedido_aguardando_idx ON pedido (atualizado_em) WHERE estado = 'AGUARDANDO';

CREATE TABLE item_pedido (
    id              UUID PRIMARY KEY,
    pedido_id       UUID         NOT NULL REFERENCES pedido (id),
    assento_id      UUID         NOT NULL,
    lote_id         UUID         NOT NULL,
    preco_centavos  BIGINT       NOT NULL,
    descricao       VARCHAR(120) NOT NULL
);
CREATE INDEX item_pedido_pedido_idx ON item_pedido (pedido_id);

CREATE TABLE pagamento (
    id                  UUID PRIMARY KEY,
    pedido_id           UUID        NOT NULL REFERENCES pedido (id),
    estado              VARCHAR(20) NOT NULL
        CHECK (estado IN ('AUTORIZANDO','AUTORIZADO','CAPTURADO','RECUSADO','CANCELADO','ESTORNO_SOLICITADO')),
    valor_centavos      BIGINT      NOT NULL,
    referencia_gateway  VARCHAR(80),
    criado_em           TIMESTAMPTZ NOT NULL DEFAULT now(),
    atualizado_em       TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- No máximo um pagamento em curso ou bem-sucedido por pedido
CREATE UNIQUE INDEX pagamento_unico_ativo_idx ON pagamento (pedido_id)
    WHERE estado IN ('AUTORIZANDO','AUTORIZADO','CAPTURADO');

-- Idempotency-Key (RNF05): escopo (usuário, método + rota, chave)
CREATE TABLE idempotencia (
    usuario_id       UUID         NOT NULL,
    escopo           VARCHAR(200) NOT NULL,
    chave            VARCHAR(128) NOT NULL,
    hash_requisicao  CHAR(64)     NOT NULL,
    estado           VARCHAR(12)  NOT NULL CHECK (estado IN ('EM_ANDAMENTO','CONCLUIDA')),
    status_http      INT,
    corpo_resposta   TEXT,
    criado_em        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expira_em        TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (usuario_id, escopo, chave)
);
CREATE INDEX idempotencia_expira_idx ON idempotencia (expira_em);
