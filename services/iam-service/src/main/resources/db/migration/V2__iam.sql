-- IAM Service (banco iam): cópia de usuários/papéis para consulta, solicitações de organizador e
-- trilha de auditoria append-only (documento 2, seção 2.3.4; RNF21; invariante I11).

CREATE TABLE usuario (
    id             UUID PRIMARY KEY,           -- sub do Keycloak
    nome_exibicao  VARCHAR(200),
    email          VARCHAR(320),
    atualizado_em  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_usuario_email ON usuario (lower(email));

CREATE TABLE perfil_papel (
    usuario_id  UUID NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    papel       VARCHAR(20) NOT NULL CHECK (papel IN ('CLIENTE','ORGANIZADOR','OPERADOR','ADMIN')),
    PRIMARY KEY (usuario_id, papel)
);

CREATE TABLE organizador (
    usuario_id         UUID PRIMARY KEY,
    razao_social       VARCHAR(200) NOT NULL,
    documento_empresa  VARCHAR(14) NOT NULL,
    estado             VARCHAR(12) NOT NULL
                       CHECK (estado IN ('SOLICITADO','APROVADO','RECUSADO','BLOQUEADO')),
    decidido_por       UUID,
    motivo             VARCHAR(500),
    atualizado_em      TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_organizador_estado ON organizador (estado, atualizado_em);

CREATE TABLE registro_auditoria (
    id           BIGSERIAL PRIMARY KEY,
    usuario_id   UUID,
    tipo         VARCHAR(40) NOT NULL,
    resultado    VARCHAR(10) NOT NULL CHECK (resultado IN ('SUCESSO','FALHA')),
    ip           VARCHAR(64),
    detalhe      VARCHAR(1000),
    ocorrido_em  TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_auditoria_usuario ON registro_auditoria (usuario_id, ocorrido_em DESC);
CREATE INDEX ix_auditoria_tipo ON registro_auditoria (tipo, ocorrido_em DESC);

-- I11: a auditoria não é alterada nem apagada, nem pelo dono da tabela.
CREATE FUNCTION auditoria_somente_insercao() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'registro_auditoria é append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER tg_auditoria_imutavel
    BEFORE UPDATE OR DELETE ON registro_auditoria
    FOR EACH ROW EXECUTE FUNCTION auditoria_somente_insercao();

CREATE TRIGGER tg_auditoria_sem_truncate
    BEFORE TRUNCATE ON registro_auditoria
    FOR EACH STATEMENT EXECUTE FUNCTION auditoria_somente_insercao();
