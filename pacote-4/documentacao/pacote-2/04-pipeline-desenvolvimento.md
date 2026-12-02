# 4. Descrição Esquemática da Pipeline de Desenvolvimento

> Versão 2.0 · 02/12/2026 · Grupo 9 · Atualizado no Pacote 4 (versão 1.0 de 04/11/2026 preservada em `pacote-2/`).
> Rótulos: **[Enunciado]** · **[Decisão do grupo, Pacote 1]** · **[Decisão do grupo, Pacote 2]** (escolha nova, aprovada pelo grupo em 04/11/2026 com os ADRs) · **[Proposta para revisão do grupo]** (detalhe ainda não revisado pelo grupo).
> **Estado real em 02/12/2026 (Pacote 4):** o repositório tem o código dos nove serviços, a SPA, o `docker-compose.yml` e os workflows `.github/workflows/ci.yml` e `release.yml`. Os comandos marcados como **executado** foram rodados localmente nesta data (evidências em `pacote-4/03-verificacao-entrega.md`). Os workflows do GitHub Actions já rodaram no GitHub: verdes na `develop` (PR #3); na `main`, a primeira execução no GitHub em 02/12/2026 (push em `main`, [run 46934299199](https://github.com/Mateus-Tieppo/construcao-de-software/actions/runs/46934299199)): lint, front-end, testes unitários com o *gate* de cobertura e build das imagens passaram; os testes de integração falharam pela versão do Testcontainers, corrigida depois. O `release.yml` teve a primeira execução em 02/12/2026 ([run 46934299129](https://github.com/Mateus-Tieppo/construcao-de-software/actions/runs/46934299129)) falhou ao resolver a tag do Trivy, corrigida depois.

## 4.1 Exigência e escopo

O enunciado exige **[Enunciado]**:
- pipeline de CI no GitHub Actions ou GitLab executando **linters, testes e compilação a cada Pull Request ou Merge na branch `develop`**;
- testes unitários cobrindo máquinas de estado com **≥ 70% de cobertura de domínio**;
- testes de integração com **Testcontainers reais de PostgreSQL e Kafka** (e Redis, que o PulsePass usa);
- ambiente completo orquestrado via **`docker-compose.yml`** (backend, frontend, bancos, Kafka e UI de mensageria);
- testes de carga como bônus desejável.

O grupo acrescentou no Pacote 1 metas próprias (rotuladas como **meta do grupo** abaixo): ArchUnit (RNF34), PIT ≥ 70% (RNF32), ≥ 90% de ramos na FSM (RNF04), gitleaks (RNF23), varredura de dependências (RNF24), Lighthouse (RNF43) e publicação de imagens no GHCR (RNF40).

## 4.2 Fluxo de ponta a ponta

```mermaid
flowchart TB
    us["História no Story Map + Issue no GitHub"]
    spec["Spec specs/USxx.md (revisada em PR)"]
    br["Branch feature/USxx-descricao"]
    dev["Implementação + testes locais<br/>agente IA supervisionado · mvn verify · npm test"]
    pr["Pull Request para develop"]
    subgraph CI["GitHub Actions: ci.yml (pull_request e push em develop)"]
      direction LR
      j1["Etapa 1 · lint +<br/>segredos"] --> j2["Etapa 2 · unitários +<br/>cobertura ≥ 70%"] --> j3["Etapa 3 · integração<br/>Testcontainers<br/>+ ArchUnit"] --> j4["Etapa 4 · build<br/>jar, SPA,<br/>imagens"] --> j5["Etapa 5 · smoke<br/>do Compose"]
      jf["Etapa 1b · lint, testes<br/>e build da SPA"] --> j4
    end
    rev["Revisão humana: 1 aprovação de outro integrante<br/>+ parecer consultivo do juiz IA"]
    dv["Squash merge em develop"]
    rel["PR develop → main + tag pacote-N / vX.Y.Z"]
    cd["release.yml: imagens no GHCR + compose de demonstração"]
    us --> spec --> br --> dev --> pr --> CI
    CI -- "verde" --> rev --> dv
    CI -- "vermelho: corrige" --> dev
    dv -- "push em develop: ci.yml roda de novo" --> CI
    dv --> rel --> cd
    classDef h fill:#efe9ff,stroke:#6b3df5
    classDef a fill:#e6f7ea,stroke:#2e8b57
    class us,spec,rev,rel h
    class j1,j2,j3,j4,j5,jf,cd a
```

*Figura 22. Pipeline de desenvolvimento. Roxo: portões humanos. Verde: etapas automatizadas.*

O merge de um PR em `develop` não é um evento próprio do GitHub Actions: ele gera um evento `push` em `develop`. Por isso o workflow usa os gatilhos `pull_request` (destinos `develop` e `main`) e `push` (branch `develop`) **[Decisão do grupo, Pacote 2]** (ADR-006).

## 4.3 Jobs da CI

| # | Job | Depende de | Ambiente | Comandos previstos | Falha quando | Artefatos | Origem |
|---|---|---|---|---|---|---|---|
| 1 | `lint` | - | `ubuntu-latest`, Temurin 21, cache Maven | `mvn -B -ntp spotless:check checkstyle:check`; `gitleaks detect --redact` | Qualquer violação de estilo ou segredo encontrado | Relatório Checkstyle | [Enunciado] lint + meta do grupo (RNF23, RNF35) |
| 1b | `frontend` | - | Node 22, cache npm | `npm ci`; `npm run lint`; `npm run typecheck`; `npm test -- --coverage`; `npm run build` | Erro de ESLint/Prettier, tipo, teste ou build | `spa-dist`, cobertura | [Enunciado] lint, testes e compilação |
| 2 | `unit` | `lint` | Temurin 21 | `mvn -B -ntp test jacoco:report jacoco:check` | Teste falhou; cobertura de linhas do pacote `domain` < 70%; ramos da FSM < 90% | `jacoco.xml` por serviço, Surefire | [Enunciado] ≥ 70% de domínio + meta do grupo (RNF04, RNF30) |
| 3 | `integration` | `unit` | `ubuntu-latest` (Docker já disponível no runner) | `mvn -B -ntp verify -Pintegration` (Testcontainers: `postgres:16`, `apache/kafka:3.8.0`, `redis:7`) + regras ArchUnit | Teste de integração ou regra de arquitetura falhou | Failsafe, logs dos contêineres em falha | [Enunciado] Testcontainers + meta do grupo (RNF31, RNF34) |
| 4 | `build` | `integration`, `frontend` | Temurin 21, Docker Buildx | `mvn -B -ntp -DskipTests package`; `docker buildx build` de cada serviço (sem publicar) | Compilação ou build de imagem falhou | JARs, imagens em cache do Buildx | [Enunciado] compilação |
| 5 | `compose-smoke` | `build` | Runner com Docker | `cp .env.example .env`; `docker compose up -d --wait --wait-timeout 300`; script de *smoke* (health de todos, login de teste, `GET /eventos`); `docker compose down -v` | Algum serviço não fica saudável em 5 min ou o *smoke* falha | `docker compose logs` em falha | Meta do grupo (RNF17, RNF37) |
| 6 | `security` | `build` | - | `trivy image` nas imagens; OWASP Dependency-Check | Vulnerabilidade crítica (só bloqueia PR para `main`) | Relatório SARIF | Meta do grupo (RNF24) |
| 7 | `mutation` | `unit` | - | `mvn -B -ntp -pl inventory-service,checkout-service org.pitest:pitest-maven:mutationCoverage` | *Mutation score* < 70% (só em PR para `main` e agendado semanal) | Relatório PIT | Meta do grupo (RNF32) |
| 8 | `ai-review` | - | Ação de revisão por IA | Comenta o PR comparando o diff com a spec | Nunca bloqueia (consultivo) | Comentário no PR | Meta do grupo (Pacote 1, 1.6) |

Duração-alvo: ≤ 15 min (RNF39). Testes de carga (k6) **não** fazem parte da CI de PR: ficam em workflow manual (`workflow_dispatch`) e são bônus do enunciado (RNF33).

### 4.3.1 Detalhes de execução

| Tema | Decisão **[Proposta para revisão do grupo]** |
|---|---|
| Docker para Testcontainers | Runners `ubuntu-latest` do GitHub já têm Docker; o Testcontainers usa o *socket* padrão. Ryuk fica ligado para limpar contêineres |
| Versões fixadas | Imagens com tag exata (`postgres:16.4`, `apache/kafka:3.8.0`, `redis:7.4`, `quay.io/keycloak/keycloak:26.0`); ações do GitHub fixadas por versão maior e revisadas pelo Dependabot |
| Caches | `actions/setup-java` com cache Maven; `actions/setup-node` com cache npm; cache de camadas do Buildx (`type=gha`) |
| Monorepo | Maven multi-módulo na raiz (`services/*`) + `frontend/`; `paths` no workflow evita rodar o job da SPA quando só o backend muda (o job obrigatório é marcado como sucesso por um *job* de agregação) |
| Relatórios | Cobertura e testes publicados como artefatos e como resumo do job (`$GITHUB_STEP_SUMMARY`) |
| Segredos | O CI não precisa de segredos reais: Testcontainers e Compose usam credenciais geradas para o teste. `GITHUB_TOKEN` só no `release.yml` para o GHCR |
| Permissões | `permissions: contents: read` por padrão; `packages: write` só no `release.yml` |

### 4.3.2 Workflow versionado (Pacote 4)

O esboço da versão 1.0 virou os arquivos reais `.github/workflows/ci.yml` e `.github/workflows/release.yml`. Diferenças em relação ao esboço:

| Job (`ci.yml`) | Gatilho | O que executa | Falha quando |
|---|---|---|---|
| `lint` | PR para `develop`/`main`, push em `develop`/`main` | `mvn spotless:check checkstyle:check`; `npm run lint` (ESLint, 0 avisos) e `npm run typecheck` | Formatação fora do Google Java Format, violação de Checkstyle, aviso de ESLint ou erro de tipo |
| `backend-unit` | após `lint` | `mvn verify`: testes `*Test`, ArchUnit (hexagonal, RNF34) e `jacoco:check` ligado à fase `verify` | Teste falho ou cobertura de linhas do pacote `domain` < 70% (RNF30) |
| `backend-integration` | após `lint`, matriz com 7 módulos | `mvn -pl <módulo> -am verify -Pintegration` (failsafe, `*IT`, Testcontainers reais: PostgreSQL, Kafka, Redis, Mailpit) | Qualquer teste de integração falho |
| `frontend` | após `lint` | `npm ci`, `npm run test:cobertura` (Vitest, limite 70% em `src/lib`), `npm run build` | Teste falho, cobertura < 70% ou build quebrado |
| `imagens` | após `backend-unit` e `frontend` | `docker compose --env-file .env.example config` e `docker compose build` | Compose inválido ou imagem que não compila |

`release.yml` (RNF40, RNF24): em push para `main`, gera a imagem de cada serviço com a tag do commit, roda Trivy (falha com vulnerabilidade CRÍTICA corrigível) e publica no GHCR com `GITHUB_TOKEN`. **[Proposta para revisão do grupo, Pacote 4]**: publica a cada merge em `main` (não só em tag), porque o volume de releases da disciplina é pequeno.

Diferenças deliberadas em relação ao esboço da versão 1.0: o smoke de Compose saiu do CI (subir 20 contêineres no runner gratuito leva mais de 15 min) e virou o script `scripts/smoke.py`, executado localmente; o teste de mutação (PIT) continua manual (`mvn -pl <módulo> org.pitest:pitest-maven:mutationCoverage`) por causa do tempo de execução. **[Proposta para revisão do grupo, Pacote 4]**

## 4.4 Ambiente Docker Compose

O `docker-compose.yml` é o ambiente de desenvolvimento e de demonstração **[Enunciado]**, com os serviços listados no RNF37 **[Decisão do grupo, Pacote 1]**. A tabela abaixo é o desenho proposto.

| Serviço Compose | Imagem / build | Rede | Volume | Saúde (healthcheck) | Depende de (saudável) | Porta no host |
|---|---|---|---|---|---|---|
| `postgres` | `postgres:16.4` | `data` | `pg-data` | `pg_isready` | - | - |
| `postgres-init` | script SQL montado em `/docker-entrypoint-initdb.d` | `data` | - | (roda na 1ª subida do Postgres) | - | - |
| `redis` | `redis:7.4` (`--appendonly yes`, ACL via arquivo) | `data` | `redis-data` | `redis-cli ping` | - | - |
| `kafka` | `apache/kafka:3.8.0` (KRaft, 1 broker) | `data` | `kafka-data` | `kafka-broker-api-versions.sh` | - | - |
| `kafka-init` | mesma imagem; cria tópicos e DLQs | `data` | - | termina com código 0 | `kafka` | - |
| `kafka-ui` | `kafbat/kafka-ui` | `data`, `ops` | - | HTTP `/actuator/health` | `kafka` | 8089 |
| `keycloak` | `quay.io/keycloak/keycloak:26.0` com `--import-realm` | `backend`, `data` | realm em `infra/keycloak/pulsepass-realm.json` | HTTP `/health/ready` | `postgres` | 8180 |
| `mailpit` | `axllent/mailpit` | `backend` | - | HTTP `/livez` | - | 8025 (UI) |
| `payment-simulator` | build `services/payment-simulator` | `backend` | - | `/actuator/health` | - | - |
| `iam-service`, `inventory-service`, `checkout-service`, `ticket-service`, `telemetry-service` | build `services/<nome>` | `backend`, `data` | `ticket-pdfs` (só Ticket) | `/actuator/health/readiness` | `postgres`, `redis`, `kafka-init` (concluído), `keycloak` | - |
| `realtime-service` | build `services/realtime-service` | `backend`, `data` | - | `/actuator/health/readiness` | `kafka`, `keycloak` | - |
| `api-gateway` | build `services/api-gateway` | `edge`, `backend` | - | `/actuator/health` | serviços de domínio | - |
| `frontend` | build `frontend/` (Nginx servindo a SPA, TLS local e proxy para `/api` e `/ws`) | `edge` | - | HTTP `/` | `api-gateway`, `realtime-service` | 8443 |
| `otel-collector`, `prometheus`, `grafana`, `jaeger` | imagens oficiais com configuração em `infra/` | `ops`, `backend` | `prom-data`, `grafana-data` | HTTP de cada um | - | 3000 (Grafana), 16686 (Jaeger) |

| Tema | Desenho |
|---|---|
| Redes | `edge` (só Nginx e Gateway), `backend` (serviços), `data` (bancos e broker), `ops` (observabilidade). Serviços de domínio não publicam portas no host |
| Inicialização | `postgres-init` cria os bancos `iam`, `inv`, `chk`, `tkt`, `tel`, `keycloak` e um usuário por banco; cada serviço aplica suas migrações Flyway ao subir; `kafka-init` cria tópicos com partições e DLQs; Keycloak importa o realm com papéis, clientes e usuários de teste |
| Configuração | Variáveis em `.env` (fora do Git); `.env.example` com valores de exemplo sem segredos reais (RNF23, RNF38). Perfis Spring `local` e `ci` |
| Recursos | Limites de memória por serviço (`mem_limit`: 512 MB por serviço Java, 1 GB Kafka, 768 MB Keycloak). Estimativa total ≈ 8 a 9 GB, compatível com o notebook de referência de 16 GB do Pacote 1 |
| Escala | `docker compose up --scale inventory-service=2 --scale ticket-service=2` sem mudar código (RNF13); o Gateway resolve réplicas pelo DNS do Compose |
| Comando de subida (**executado** em 02/12/2026) | `cp .env.example .env` (trocar os valores `troque-...`) e `docker compose up -d --build --wait` |

**Diferenças entre o desenho acima e o `docker-compose.yml` real (Pacote 4)** **[Proposta para revisão do grupo, Pacote 4]**:

| Desenho (v1.0) | Implementado | Motivo |
|---|---|---|
| Quatro redes (`edge`, `backend`, `data`, `ops`) | Uma rede `backend`; só o Nginx (8080) e o Keycloak (8180) publicam porta em todas as interfaces; Gateway, Kafka UI, Mailpit, Jaeger, Prometheus e Grafana publicam só em `127.0.0.1` | Simplicidade no ambiente local; a fronteira de confiança continua no Gateway (JWT e rate limit) |
| Nginx com TLS em 8443 | Nginx em HTTP 8080 | Ambiente local; TLS fica para a implantação real (RNF23 parcial) |
| `otel-collector` | Serviços exportam OTLP direto para o Jaeger | Um contêiner a menos; o trace id continua propagado por HTTP e Kafka |
| `postgres-init` como serviço | Script `infra/postgres/01-bancos.sh` em `/docker-entrypoint-initdb.d` | Mesmo efeito |
| `mem_limit` por serviço | Não definido; JVM com `-XX:MaxRAMPercentage=70` | O consumo medido (≈ 250 a 400 MB por serviço Java) coube no notebook |
| Healthcheck com início em 60 s | `start-period` de 240 s e 30 tentativas | Medido: com 20 contêineres subindo juntos, os serviços Java levaram até 3 min para ficar prontos |
| `kafka-exporter` não previsto | Incluído | Métrica de lag dos consumer groups para o Grafana e os alertas (US37) |

## 4.5 Build de imagem, publicação e implantação

| Etapa | Quando | Onde | Estado |
|---|---|---|---|
| Build de imagem | Todo PR e push em `develop` (job `imagens`) | Runner do GitHub, sem publicar | Versionado; build local executado em 02/12/2026 |
| Publicação | Merge em `main` (`release.yml`) | GHCR, tags `<sha>` e `latest` (RNF40) | Versionado; a primeira execução em 02/12/2026 ([run 46934299129](https://github.com/Mateus-Tieppo/construcao-de-software/actions/runs/46934299129)) falhou ao resolver a tag do Trivy, corrigida depois |
| Implantação | Manual: `docker compose up -d --build --wait` | Máquina de um integrante ou laboratório | Executado localmente em 02/12/2026 |

**Sem implantação em nuvem** **[Decisão do grupo, Pacote 1 (P07)]**: a Visão define execução local/acadêmica. O fórum da disciplina sobre e-mails para a AWS Academy (26/10/2026) não muda sozinho o escopo desta entrega; se o professor pedir implantação na AWS, o grupo registrará um novo ADR.

## 4.6 Compromissos de infraestrutura: estado real em 02/12/2026

| Item | Estado em 04/11/2026 | Estado em 02/12/2026 | História |
|---|---|---|---|
| Projeto Maven multi-módulo (`services/pom.xml`) | Não iniciado | 9 módulos: `platform-commons`, `payment-simulator`, `inventory-service`, `checkout-service`, `ticket-service`, `iam-service`, `telemetry-service`, `realtime-service`, `api-gateway` | US32 |
| `docker-compose.yml` | Não iniciado | 20 contêineres; subida completa e smoke ponta a ponta executados | US32 |
| `.github/workflows/ci.yml` e `release.yml` | Não iniciado | Versionados; executados no GitHub (verdes na `develop`; na `main`, falhas de integração e do Trivy corrigidas em 02/12/2026) e localmente | US33 |
| Branch `develop` e proteção | Não existia | `develop` existe no GitHub (PR #3); proteção de branch não verificada por este documento | US33 |
| Testes de carga (k6) | Não iniciado | `load-tests/disputa-assento.js` e `load-tests/catalogo-rampa.js` executados localmente | RNF33 |

## 4.7 Rastreabilidade

| Requisito | Seção |
|---|---|
| CI a cada PR ou merge em `develop` com lint, testes e compilação [Enunciado], RNF39, US33 | 4.2, 4.3 |
| ≥ 70% de cobertura de domínio [Enunciado], RNF30 | 4.3 (job `unit`) |
| Testcontainers PostgreSQL e Kafka (e Redis) [Enunciado], RNF31 | 4.3 (job `integration`) |
| Compose completo [Enunciado], RNF17, RNF37, US32 | 4.4 |
| Testes de carga (bônus) [Enunciado], RNF33 | 4.3 (workflow manual) |
| RNF23, RNF24, RNF32, RNF34, RNF35, RNF40 | 4.3, 4.5 |
