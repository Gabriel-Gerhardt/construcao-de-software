-- Banco "tkt": ingressos, validações, notificações e projeções (documento 2, seção 2.3.3)

-- Projeção de inventario.catalogo.v1 (evento e operadores vinculados)
CREATE TABLE evento_projecao (
    evento_id       UUID PRIMARY KEY,
    organizador_id  UUID,
    nome            VARCHAR(160) NOT NULL,
    inicio          TIMESTAMPTZ,
    local_nome      VARCHAR(160),
    cidade          VARCHAR(80),
    estado          VARCHAR(12)
);

CREATE TABLE operador_projecao (
    evento_id    UUID NOT NULL,
    operador_id  UUID NOT NULL,
    PRIMARY KEY (evento_id, operador_id)
);
CREATE INDEX operador_projecao_operador_idx ON operador_projecao (operador_id);

CREATE TABLE ingresso (
    id              UUID PRIMARY KEY,
    item_pedido_id  UUID         NOT NULL UNIQUE,  -- invariante I8: um ingresso por assento
    pedido_id       UUID         NOT NULL,
    evento_id       UUID         NOT NULL,
    titular_id      UUID         NOT NULL,
    titular_nome    VARCHAR(160),
    titular_email   VARCHAR(200),
    setor_assento   VARCHAR(120) NOT NULL,
    codigo          VARCHAR(12)  NOT NULL UNIQUE,
    estado          VARCHAR(12)  NOT NULL CHECK (estado IN ('PENDENTE','EMITIDO','UTILIZADO')),
    criado_em       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    emitido_em      TIMESTAMPTZ,
    utilizado_em    TIMESTAMPTZ,
    assinatura_qr   TEXT,
    caminho_pdf     VARCHAR(300)
);
CREATE INDEX ingresso_titular_idx ON ingresso (titular_id, criado_em DESC);
CREATE INDEX ingresso_pedido_idx ON ingresso (pedido_id);

CREATE TABLE job_pdf (
    ingresso_id         UUID PRIMARY KEY REFERENCES ingresso (id),
    estado              VARCHAR(12) NOT NULL CHECK (estado IN ('PENDENTE','CONCLUIDO','FALHOU')),
    tentativas          INT         NOT NULL DEFAULT 0,
    ultimo_erro         TEXT,
    proxima_tentativa   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX job_pdf_pendente_idx ON job_pdf (proxima_tentativa) WHERE estado = 'PENDENTE';

CREATE TABLE validacao (
    id           UUID PRIMARY KEY,
    ingresso_id  UUID REFERENCES ingresso (id),
    evento_id    UUID,
    operador_id  UUID        NOT NULL,
    resultado    VARCHAR(16) NOT NULL
        CHECK (resultado IN ('LIBERADO','JA_UTILIZADO','INVALIDO','NAO_AUTORIZADO')),
    lido_em      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE notificacao (
    id           UUID PRIMARY KEY,
    ingresso_id  UUID        NOT NULL REFERENCES ingresso (id),
    canal        VARCHAR(8)  NOT NULL CHECK (canal IN ('EMAIL','TELA')),
    estado       VARCHAR(8)  NOT NULL CHECK (estado IN ('PENDENTE','ENVIADA','FALHOU')),
    tentativas   INT         NOT NULL DEFAULT 0,
    message_id   VARCHAR(200) NOT NULL,
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (ingresso_id, canal)
);
