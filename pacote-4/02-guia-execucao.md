# 2. Guia de execução do PulsePass (Pacote 4)

> Versão 1.0 · 02/12/2026 · Grupo 9. Passo a passo para subir, usar e testar o produto completo.

## 2.1 Pré-requisitos

| Ferramenta | Versão usada na verificação | Para quê |
|---|---|---|
| Docker Desktop / Docker Engine com Compose v2 | Compose v2 (Docker Desktop, Windows 11) | Subir os 20 contêineres |
| Java 21 + Maven 3.9 | Temurin 21, Maven 3.9.9 | Testes do back-end (opcional; as imagens compilam sozinhas) |
| Node.js 22 | 22 | Testes e desenvolvimento da SPA (opcional) |
| Python 3 | 3.x | `scripts/smoke.py` |
| k6 (ou a imagem `grafana/k6`) | 0.55.0 | Testes de carga (opcional) |

Memória: com tudo no ar, o consumo medido foi de cerca de 5 GB. Recomenda-se reservar 8 GB ao Docker.

## 2.2 Subir o ambiente

1. Copie o arquivo de exemplo: `cp .env.example .env`.
2. Troque **todos** os valores `troque-...` do `.env`. O arquivo não é versionado. Para gerar os valores:
   - senhas: `openssl rand -base64 24`;
   - `IAM_SESSAO_CHAVE` e `TICKET_QR_SEED`: `openssl rand -base64 32`.
3. Suba o ambiente:

   ```bash
   docker compose up -d --build --wait
   ```

   A primeira subida compila os nove serviços e leva vários minutos. Os healthchecks dão até 4 minutos para cada serviço Java ficar pronto.
4. Confira: `docker compose ps`. Todos os serviços devem estar `healthy`, e `kafka-init` deve ter saído com código 0.

## 2.3 Endereços

| O quê | URL | Observação |
|---|---|---|
| SPA (usuário final) | http://localhost:8080 | Nginx: `/api`, `/auth` e `/ws` vão para o Gateway |
| Keycloak (console) | http://localhost:8180 | Usuário `admin`, senha `KEYCLOAK_ADMIN_PASSWORD` |
| API Gateway (direto) | http://127.0.0.1:8088 | Só para depuração |
| Kafka UI | http://127.0.0.1:8089 | Tópicos, consumer groups e DLQs |
| Mailpit | http://127.0.0.1:8025 | E-mails com o PDF do ingresso |
| Jaeger | http://127.0.0.1:16686 | Traces |
| Prometheus | http://127.0.0.1:9090 | Alvos e regras de alerta |
| Grafana | http://127.0.0.1:3000 | Painel "PulsePass · Operação"; usuário `admin`, senha `GRAFANA_ADMIN_PASSWORD` |

## 2.4 Usuários de demonstração

Todos usam a senha definida em `DEMO_SENHA`. Novos clientes podem se cadastrar pela tela de login do Keycloak.

| Usuário | Papéis |
|---|---|
| `cliente@pulsepass.local` | Cliente |
| `organizador@pulsepass.local` | Cliente, Organizador |
| `operador@pulsepass.local` | Operador |
| `admin@pulsepass.local` | Cliente, Admin |

## 2.5 Roteiro de demonstração

1. **Organizador.**
   - Em "Meus eventos", criar o evento e um setor numerado.
   - Criar um lote com a janela de vendas aberta.
   - Vincular o operador e publicar.
2. **Cliente.**
   - Abrir o evento no catálogo, escolher assentos e reservar. O cronômetro de 10 minutos aparece.
   - Pagar com qualquer cartão final diferente de `0002`. O final `0002` simula recusa.
   - O pedido passa a PAGO na tela, em tempo real. O ingresso aparece em "Meus ingressos" com QR e PDF, e o e-mail chega ao Mailpit.
3. **Concorrência.** Com dois navegadores, tente reservar o mesmo assento. O segundo recebe "assento indisponível", e o mapa do primeiro atualiza sozinho.
4. **Operador.** Na Portaria, escolher o evento e colar o conteúdo do QR.
   - Na primeira leitura, o resultado é LIBERADO.
   - Na segunda leitura, o resultado é JÁ UTILIZADO.
5. **Organizador.** No painel do evento, conferir o funil e as vendas por lote.
6. **Admin.** Conferir as abas:
   - Organizadores (aprovar ou recusar solicitações);
   - Usuários e papéis;
   - Auditoria;
   - Telemetria.

## 2.6 Testes

| O quê | Comando | Onde roda |
|---|---|---|
| Lint do back-end | `cd services && mvn spotless:check checkstyle:check` | Local e CI (`lint`) |
| Unitários, ArchUnit e cobertura de domínio ≥ 70% | `cd services && mvn verify` | Local e CI (`backend-unit`) |
| Integração (Testcontainers; exige Docker) | `cd services && mvn verify -Pintegration` | Local e CI (`backend-integration`) |
| Front-end | `cd frontend && npm ci && npm run lint && npm run typecheck && npm run test:cobertura && npm run build` | Local e CI (`frontend`) |
| Smoke ponta a ponta (Compose no ar) | `DEMO_SENHA=... python scripts/smoke.py` | Local |
| Carga: disputa do mesmo assento | `DEMO_SENHA=... k6 run load-tests/disputa-assento.js` | Local |
| Carga: rampa do catálogo | `k6 run load-tests/catalogo-rampa.js` | Local |
| Mutação (domínio) | `cd services && mvn -pl inventory-service -am test org.pitest:pitest-maven:mutationCoverage` | Manual |

Sem k6 instalado, use a imagem com a rede do host:

```bash
docker run --rm --network host -e DEMO_SENHA -v "$PWD/load-tests:/scripts:ro" grafana/k6:0.55.0 run /scripts/disputa-assento.js
```

O rate limit do Gateway é por usuário ou IP. Em teste local, a maior parte da carga sai de um único IP, então as respostas 429 são esperadas. Os limites podem ser ajustados no `.env` com `LIMITE_POR_SEGUNDO`, `LIMITE_RAJADA`, `LIMITE_PEDIDOS_POR_SEGUNDO` e `LIMITE_PEDIDOS_RAJADA` (padrões: 50, 100, 5 e 10).

## 2.7 Encerrar

- `docker compose down` mantém os dados.
- `docker compose down -v` apaga bancos, tópicos e PDFs.
