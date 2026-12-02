# 1. Registro de atualizações do Pacote 4

> Versão 1.0 · 02/12/2026 · Grupo 9. O enunciado pede, para o Pacote 4, o "link para o repositório com o produto completo" e a "documentação entregue nos pacotes 1 e 2 atualizada". Este registro lista o que mudou no código e nos documentos.

## 1.1 Onde está cada coisa

| Item | Caminho |
|---|---|
| Serviços (Maven multi-módulo, Java 21, Spring Boot 3.4) | `services/` |
| SPA (React 18 + TypeScript + Vite) | `frontend/` |
| Ambiente completo | `docker-compose.yml`, `.env.example`, `infra/` |
| CI/CD | `.github/workflows/ci.yml`, `.github/workflows/release.yml` |
| Smoke ponta a ponta | `scripts/smoke.py` |
| Testes de carga (k6) | `load-tests/` |
| Documentação dos Pacotes 1 e 2 atualizada | `pacote-4/documentacao/` |
| Guia de execução | `pacote-4/02-guia-execucao.md` |
| Verificação e evidências | `pacote-4/03-verificacao-entrega.md` |

As pastas `pacote-1/` e `pacote-2/` ficam como estavam, como registro do que foi entregue em cada prazo. A versão atualizada de cada documento está em `pacote-4/documentacao/`.

## 1.2 Produto: o que foi construído

| Módulo do enunciado | Serviços | Principais entregas |
|---|---|---|
| Identidade e Governança | `iam-service`, `api-gateway` | Login com Keycloak por BFF (PKCE), refresh token cifrado no Redis com rotação e detecção de reúso, logout com revogação verificada no Gateway, credenciamento de organizador (CNPJ), gestão de papéis, auditoria só de inclusão, RBAC nos quatro perfis |
| Inventário e Concorrência | `inventory-service` | Eventos, setores (numerado e pista), lotes, operadores, publicação, catálogo com cache, reserva atômica sem overselling, expiração em 10 min |
| Transações e Checkout | `checkout-service`, `payment-simulator` | FSM do pedido (Criado, Reservado, Aguardando, Pago, Expirado), Idempotency-Key, pagamento com timeout, retry e Circuit Breaker, reconciliação, Transactional Outbox |
| Emissão e Notificações | `ticket-service`, `realtime-service` | Ingresso em PDF com QR assinado (Ed25519), e-mail com o PDF anexado, validação de uso único na portaria, WebSocket (STOMP) para o mapa de assentos e o status do pedido |
| Telemetria e DevOps | `telemetry-service`, `infra/`, CI | Ingestão de navegação, agregação por minuto, painéis do organizador e do admin, Prometheus com alertas, Grafana, Jaeger, Kafka UI, kafka-exporter |
| Comum | `platform-commons` | Envelope de eventos, Outbox e Inbox, DLQ, segurança JWT padrão e tratamento de erros (ProblemDetail) |

## 1.3 Alterações feitas na finalização (02/12/2026)

Problemas encontrados pelos próprios testes durante a verificação final, e as correções aplicadas:

| Problema encontrado | Como foi encontrado | Correção |
|---|---|---|
| Keycloak não subia: "Unable to find composite realm role: uma_authorization" | Primeira subida do Compose | `offline_access` e `uma_authorization` declarados em `infra/keycloak/realm-pulsepass.json` |
| A imagem Docker copiava o *jar* sem dependências (89 KB) | Comparação dos artefatos em `target/` | `services/Dockerfile` passou a copiar `target/app.jar` (75 MB, executável) |
| Healthchecks desistiam antes de os serviços Java ficarem prontos | Subida do Compose (até 3 min por serviço com 20 contêineres) | `start-period` de 240 s e 30 tentativas; a verificação usa `127.0.0.1` |
| Nginx marcado como `unhealthy` | `docker inspect`: `wget` tentava `localhost` em IPv6 | Healthcheck do front-end em `127.0.0.1` |
| Simulador de pagamento fora do Prometheus (HTTP 404) | Alvos do Prometheus | Dependência `micrometer-registry-prometheus` |
| *Gate* de cobertura de domínio não ligado ao build | Revisão do `pom.xml` | `jacoco:check` na fase `verify`. Confirmado que falha: com o limite em 95%, o build do Ticket (91%) quebra |
| Formatação fora do padrão | `mvn spotless:check` | `mvn spotless:apply` (só formatação), depois Spotless e Checkstyle sem violações |
| Limites do rate limit não configuráveis pelo Compose | Teste de carga | Variáveis `LIMITE_*` repassadas ao `api-gateway` e documentadas no `.env.example` |
| Arquivo gerado `tsconfig.tsbuildinfo` sem `.gitignore` | `git status` | `*.tsbuildinfo` no `.gitignore` |
| No macOS, os bancos dos serviços não eram criados e o Compose não subia: `01-bancos.sh: bad interpreter: Permission denied` | Segunda verificação, em macOS, a partir de um clone novo (no Windows o *bind mount* aparece como executável e esconde o defeito) | `infra/postgres/01-bancos.sh` e `infra/kafka/criar-topicos.sh` versionados como executáveis (modo `100755`) |
| Job `backend-integration` da CI falhou no GitHub: "client version 1.32 is too old" | Primeira execução do `ci.yml` no push para `main` | `testcontainers.version` fixado em 1.21.4 no `services/pom.xml` (mesma correção do Pacote 3, commit `b820e33`, que não estava nesta linha) |
| `release.yml` falhou: "unable to find version `0.28.0`" | Primeira execução do `release.yml` | `aquasecurity/trivy-action@v0.28.0` (as tags da action têm o prefixo `v`) |

Também foram adicionados nesta data:

- `.github/workflows/ci.yml` e `release.yml`;
- `scripts/smoke.py`;
- `load-tests/` (k6);
- os documentos de `pacote-4/`.

## 1.4 Documentação dos Pacotes 1 e 2: o que foi atualizado

| Documento (em `pacote-4/documentacao/`) | Atualização |
|---|---|
| `pacote-1/01-processo-desenvolvimento-ia.md` | Nova seção 1.10: como o ciclo SDD foi aplicado à implementação, os controles ligados ao build e os defeitos que os testes encontraram |
| `pacote-1/02-documento-visao.md` | Versão 2.0: escopo mantido; aponta para o estado das histórias e dos RNFs |
| `pacote-1/03-backlog-story-mapping.md` | Nova seção 3.6: estado de cada história (30 atendidas e 7 parciais), com evidência e lacuna |
| `pacote-1/04-requisitos-nao-funcionais.md` | Nova seção 4.10: estado de cada RNF (demonstrado, implementado, parcial ou não demonstrado), com as medições reais |
| `pacote-1/05-mockups-mapa-navegacao.md` | Nova seção 5.7: rotas reais da SPA por papel e diferenças em relação aos mockups |
| `pacote-2/01-arquitetura-c4.md` | Nova seção 1.7.1: correspondência entre contêineres e componentes do C4 e os módulos e classes; decisões tomadas na implementação (BFF, revogação por usuário, portaria, Ed25519) |
| `pacote-2/02-modelo-dados-conceitual.md` | "Lote × assento" marcado como implementado; nova seção 2.7.1 com as tabelas reais por banco e as chaves do Redis |
| `pacote-2/03-mensageria-kafka.md` | Telemetria sem Outbox marcada como implementada; nova seção 3.10.1 (tópicos, Outbox, Inbox, DLQ e grupos reais; mudanças compatíveis de contrato: `loteId` e `lotes[]`) |
| `pacote-2/04-pipeline-desenvolvimento.md` | Estado real: o workflow versionado substitui o esboço; diferenças entre o Compose real e o desenho; seção 4.6 com o estado em 02/12/2026 |
| `pacote-2/05-processo-gcs.md` | Seção 5.8 com o estado real: `develop` existe; não há tags; commit direto em `main`; as duas linhas de código não integradas; passos pendentes |
| `pacote-2/adr/`, `pacote-2/contratos/` | Copiados sem alteração. O contrato v1 recebeu só campos opcionais, conforme a regra 3.3.1 |

## 1.5 Decisões que dependem do grupo

Tudo que foi decidido durante a implementação e não estava nos Pacotes 1 e 2 está marcado como **[Proposta para revisão do grupo, Pacote 4]**. São quatro pontos:

1. Integrar esta linha de código com a de `origin/develop` (checkpoint do Pacote 3), por PR e com revisão humana.
2. Ativar a proteção de `main` e `develop` e criar as tags `pacote-1` a `pacote-4`.
3. Aprovar ou ajustar as diferenças entre o Compose real e o desenho: uma rede só, sem TLS local e sem `otel-collector`.
4. Aprovar ou ajustar o tratamento das lacunas listadas na seção 3.6 do backlog.
