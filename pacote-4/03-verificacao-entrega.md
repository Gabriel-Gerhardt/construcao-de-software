# 3. Verificação e evidências da entrega (Pacote 4)

> Versão 1.0 · 02/12/2026 · Grupo 9. Registra **somente** o que foi executado de fato, com o resultado obtido. O que não foi executado aparece como pendente.

## 3.1 Ambiente da verificação

| Item | Valor |
|---|---|
| Máquina | Notebook Windows 11 Pro, Docker Desktop, cerca de 7,7 GB de memória disponível ao Docker |
| JDK local | 22.0.2 (o projeto compila para Java 21; a CI usa Temurin 21) |
| Maven | 3.9.9 |
| Node.js | 22 |
| Segredos | Arquivo `.env` gerado com valores aleatórios **fora do repositório**; nenhum segredo foi versionado |
| Segunda máquina (seção 3.2.2) | MacBook com Apple Silicon (8 núcleos, 16 GB, o ambiente de referência dos RNFs), Docker Desktop 4.47 com 8 GB, JDK 21.0.7, k6 2.4.0 nativo |

## 3.2 Resultados

| # | Verificação | Comando | Resultado |
|---|---|---|---|
| 1 | Lint do back-end | `mvn spotless:check checkstyle:check` | **OK**: 0 violações de Checkstyle nos 10 módulos, Spotless limpo (depois do `spotless:apply`) |
| 2 | Unitários, ArchUnit e *gate* de cobertura | `mvn verify` | **BUILD SUCCESS**; 189 testes. "All coverage checks have been met" em todos os módulos |
| 3 | O *gate* de cobertura realmente falha | `mvn -pl ticket-service -am verify -Dcoverage.domain.minimum=0.95` | **BUILD FAILURE** esperado: "Coverage checks have not been met" (Ticket tem 91%) |
| 4 | Integração com Testcontainers (PostgreSQL, Kafka, Redis, Mailpit reais) | `mvn verify -Pintegration` | **BUILD SUCCESS** nos 10 módulos: 189 testes unitários e 20 de integração, todos passando. Integração: Inventory 5, Checkout 5, Ticket 1, IAM 2, Telemetry 1, Realtime 2, Gateway 4 |
| 5 | Front-end | `npm run lint`, `npm run typecheck`, `npm run test:cobertura`, `npm run build` | **OK**: ESLint com 0 avisos, `tsc` sem erros, 17 testes Vitest passando, 85,71% de linhas em `src/lib` (limite de 70%), build gerado |
| 6 | Compose válido | `docker compose --env-file .env.example config --quiet` | **OK** |
| 7 | Ambiente completo | `docker compose up -d --build --wait` | **OK**: 20 contêineres; todos os serviços `healthy`; `kafka-init` saiu com código 0 |
| 8 | Smoke ponta a ponta | `python scripts/smoke.py` | **SMOKE OK: 24 verificações** (seção 3.3) |
| 9 | E-mail | API do Mailpit | 1 mensagem "Seu ingresso PulsePass: Smoke …" com 1 anexo (PDF) |
| 10 | Métricas | API do Prometheus `/api/v1/targets` | 9 alvos `up`: 8 serviços e o kafka-exporter. O simulador estava `down` (404) antes da correção |
| 11 | Rastreamento | API do Jaeger `/api/services` | Traces dos 7 serviços: realtime, gateway, telemetry, ticket, iam, inventory e checkout |
| 12 | Grafana e SPA | `GET /api/health` e `GET /` | HTTP 200 nos dois |
| 13 | Carga: disputa do mesmo assento | `k6 run load-tests/disputa-assento.js` (50 VUs) | **0 overselling**: 1 pedido criado, 15 respostas 409, 34 respostas 429; p95 de 2,72 s |
| 14 | Carga: rampa do catálogo | `k6 run load-tests/catalogo-rampa.js` (até 100 VUs) | 6.569 requisições (54 req/s); 100% dos *checks* OK; 1.951 respostas 429 (rate limit por IP); p95 de 917 ms nas respostas 2xx. **Limite de p95 < 500 ms não atingido** neste ambiente |

### 3.2.2 Segunda verificação, em macOS (02/12/2026)

Feita a partir de um clone novo da `main`, na máquina de referência dos RNFs (seção 3.1).

| # | Verificação | Resultado |
|---|---|---|
| 15 | `docker compose up -d --build --wait` | **Falhou** antes da correção: o Postgres não executou `01-bancos.sh` ("bad interpreter: Permission denied") e os bancos dos serviços não foram criados. Depois de versionar os scripts como executáveis: **20 contêineres `healthy`** em 2 min 46 s |
| 16 | `python scripts/smoke.py` | **SMOKE OK: 24 verificações** |
| 17 | `k6 run load-tests/disputa-assento.js` (50 VUs) | **0 overselling**: 1 pedido criado, 9 respostas 409, 40 respostas 429; p95 de 175 ms |
| 18 | `k6 run load-tests/catalogo-rampa.js` (até 100 VUs) | 7.969 requisições; 100% dos *checks* OK; 3.021 respostas 429 (rate limit por IP); **p95 de 13 ms** nas respostas 2xx (limite de 500 ms atingido) |
| 19 | Catálogo a 2.000 req/s (taxa constante por 60 s, rate limit do Gateway elevado só para o teste) | **Meta do RNF09 não atingida**: o ambiente sustentou cerca de 590 req/s, com p95 de 5,2 s e 0% de erros; 83.127 iterações descartadas pelo k6. Acerto do cache do catálogo: 99,86% (36.824 acertos e 51 faltas), então o gargalo não é o banco |

Observações sobre o item 19: toda a carga saiu da mesma máquina que rodava os 20 contêineres, e um proxy de VPN do sistema intermediava o tráfego local. O teste do RNF10 com 1.000 VUs não foi executado.

### 3.2.1 Cobertura de linhas do pacote de domínio (JaCoCo, `mvn verify`)

| Módulo | Cobertura | Linhas |
|---|---|---|
| api-gateway | 100,0% | 10/10 |
| checkout-service | 100,0% | 144/144 |
| iam-service | 98,8% | 158/160 |
| inventory-service | 95,4% | 104/109 |
| payment-simulator | 100,0% | 38/38 |
| platform-commons (`events`) | 97,1% | 34/35 |
| realtime-service | 100,0% | 20/20 |
| telemetry-service | 100,0% | 33/33 |
| ticket-service | 91,0% | 61/67 |

Exigência do enunciado: ≥ 70%. Todos os módulos atendem.

## 3.3 Smoke ponta a ponta (02/12/2026)

`scripts/smoke.py` passou pelo Nginx, pelo Gateway e pelos serviços reais, com login real no Keycloak:

```
ok      login do operador (Keycloak + BFF)
ok      login do organizador
ok      login do cliente
ok      organizador cria evento
ok      organizador cria setor numerado 2x5
ok      organizador cria lote
ok      lista de operadores vem do IAM
ok      organizador vincula operador
ok      organizador publica o evento
ok      catálogo público lista o evento
ok      mapa de assentos com 10 lugares
ok      pedido criado e assento reservado
ok      mesma Idempotency-Key devolve o mesmo pedido
ok      outro pedido para o mesmo assento é recusado (409)
ok      mapa mostra o assento RESERVADO
ok      pagamento sem Idempotency-Key é rejeitado (400)
ok      pagamento solicitado
ok      repetir o pagamento com a mesma chave é seguro
ok      pedido chegou a PAGO
ok      ingresso emitido (31B0B5A811)
ok      PDF do ingresso baixado (%PDF-)
ok      outro usuário não baixa o PDF (403)
ok      operador vinculado consulta o ingresso na portaria
ok      painel do evento (telemetria) responde

SMOKE OK: 24 verificações
```

## 3.4 Requisitos de domínio do `CLAUDE.md` contra as evidências

| Requisito | Evidência |
|---|---|
| Zero overselling | `ReservaConcorrenteIT` (200 compradores, 1 reserva); k6 com 50 VUs: 1 pedido; smoke: 409 |
| Reserva expira em 10 min | `ReservaConcorrenteIT.expiracao...`, `CheckoutFluxoIT.pagamentoTardio...` |
| FSM do pedido | `PedidoFsmTest` e `CheckoutFluxoIT`; smoke chega a PAGO |
| Idempotency-Key | `CheckoutFluxoIT`; smoke (400 sem chave; repetição segura) |
| Transactional Outbox para Kafka | ITs com Kafka real em Inventory, Checkout, Ticket e IAM |
| RBAC com 4 perfis | Smoke com os 3 perfis operacionais e 403 entre usuários; `BffEContasIT` com o Admin |
| Keycloak | Realm importado; login real no smoke |
| Microsserviços | 9 módulos; 20 contêineres no Compose |
| Ingresso em PDF com QR | Smoke (`%PDF-`); `EmissaoEValidacaoIT` (QR adulterado resulta em INVALIDO) |
| Tempo real (WebSocket) | `TempoRealIT` (STOMP real) |
| Telemetria | `PaineisIT`; smoke (painel); Prometheus, Grafana e Jaeger no ar |

## 3.5 Pendências reais (não alegadas como feitas)

1. **CI no GitHub.** O `ci.yml` já rodou: na `develop`, a CI do PR #3 passou; na `main`, a primeira execução no GitHub em 02/12/2026 (push em `main`, [run 46934299199](https://github.com/Mateus-Tieppo/construcao-de-software/actions/runs/46934299199)): lint, front-end, testes unitários com o *gate* de cobertura e build das imagens passaram; os testes de integração falharam pela versão do Testcontainers, corrigida depois (versão 1.21.4, `mvn verify -Pintegration` com BUILD SUCCESS localmente). O `release.yml` teve a primeira execução em 02/12/2026 ([run 46934299129](https://github.com/Mateus-Tieppo/construcao-de-software/actions/runs/46934299129)) falhou ao resolver a tag do Trivy, corrigida depois (`v0.28.0`). Falta registrar uma execução verde dos dois workflows com essas correções.
2. **Integração das linhas de código.** `origin/develop`, com o checkpoint do Pacote 3, e esta linha não estão integradas. Ver o documento 5, seção 5.8.
3. **Proteção de branch e tags de baseline.** Não estão configuradas (seção 5.8).
4. **Teste de mutação (PIT).** Configurado, mas não executado nesta entrega.
5. **Metas de desempenho (RNF09, RNF10).** Não demonstradas. Na segunda máquina, os testes do repositório ficaram dentro do limite (itens 17 e 18), mas o catálogo sustentou cerca de 590 req/s, abaixo dos 2.000 req/s do RNF09 (item 19). O teste do RNF10 com 1.000 VUs não foi executado. Os números estão nos itens 13, 14 e 17 a 19.
6. **Lacunas funcionais.** Sete histórias parciais, listadas na seção 3.6 do backlog atualizado: US02, US05, US07, US08, US15, US33 e US37.
7. **Revisão humana.** As decisões marcadas **[Proposta para revisão do grupo, Pacote 4]** ainda precisam de revisão de um integrante antes do merge.
8. **Submissão no Moodle.** Não foi feita pelo assistente: cabe ao grupo enviar o link do repositório e este PDF.
