# PulsePass: Trabalho Final de Construção de Software (PUCRS 2026/2), Grupo 9

Plataforma distribuída de bilhetagem, reserva e acesso para megaeventos. É composta por nove serviços Spring Boot (Java 21) e uma SPA em React + TypeScript. Usa Keycloak, PostgreSQL, Redis e Kafka, com observabilidade por Prometheus, Grafana e Jaeger, tudo orquestrado por Docker Compose.

## Subir o produto

```bash
cp .env.example .env          # troque todos os valores "troque-..." (o .env não vai para o Git)
docker compose up -d --build --wait
```

- Usuários finais: SPA em http://localhost:8080.
- Administração do Keycloak: http://localhost:8180.
- Ferramentas (Kafka UI, Mailpit, Jaeger, Prometheus, Grafana) e usuários de demonstração: ver o [guia de execução](pacote-4/02-guia-execucao.md).

## Estrutura

| Pasta | Conteúdo |
|---|---|
| `services/` | Maven multi-módulo: `platform-commons`, `payment-simulator`, `inventory-service`, `checkout-service`, `ticket-service`, `iam-service`, `telemetry-service`, `realtime-service`, `api-gateway` |
| `frontend/` | SPA (React 18, TypeScript, Vite), servida por Nginx |
| `infra/` | Realm do Keycloak, criação de bancos e tópicos, Prometheus (alertas) e Grafana |
| `.github/workflows/` | `ci.yml` (lint, testes, cobertura ≥ 70%, Testcontainers, build) e `release.yml` (GHCR e Trivy) |
| `scripts/smoke.py` | Smoke ponta a ponta contra o Compose |
| `load-tests/` | Testes de carga k6 (disputa do mesmo assento e rampa do catálogo) |
| `pacote-1/`, `pacote-2/` | Documentos como foram entregues nos prazos dos Pacotes 1 e 2 |
| `pacote-4/` | Entrega do Pacote 4: registro de atualizações, guia, verificação, documentação dos Pacotes 1 e 2 atualizada e `Pacote4_Grupo9.pdf` |
| `contexto/` | Enunciado e material da disciplina (somente leitura) |

## Testes

```bash
cd services && mvn verify                 # unitários, ArchUnit e cobertura de domínio >= 70%
cd services && mvn verify -Pintegration   # + integração com Testcontainers (exige Docker)
cd frontend && npm ci && npm run lint && npm run test:cobertura && npm run build
DEMO_SENHA=... python scripts/smoke.py    # com o Compose no ar
```

## Entregas

| Pacote | Prazo | Onde |
|---|---|---|
| 1: Processo de Desenvolvimento e Requisitos | 14/10/2026 | `pacote-1/` (PDF `Pacote1_Grupo9.pdf`) |
| 2: Arquitetura e Infraestrutura | 04/11/2026 | `pacote-2/` (PDF `Pacote2_Grupo9.pdf`) |
| 3: Checkpoint do Desenvolvimento | 23/11/2026 | Branch `develop` (pasta `pacote-3/`) |
| 4: Produto Completo | 02/12/2026 | Este repositório e `pacote-4/` (PDF `Pacote4_Grupo9.pdf`) |

Enunciado completo: `contexto/01-enunciado-projeto-final.md`. PDF do Pacote 4: `cd pacote-4 && npm ci && npm run pdf` (requer Google Chrome).
