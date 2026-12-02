#!/bin/sh
# Database per Service (ADR-001): um banco e um usuário por serviço, mais o do Keycloak.
# As senhas vêm do .env (nunca versionadas).
set -eu

criar() {
  banco="$1"; usuario="$2"; senha="$3"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<SQL
CREATE USER $usuario WITH PASSWORD '$senha';
CREATE DATABASE $banco OWNER $usuario;
REVOKE ALL ON DATABASE $banco FROM PUBLIC;
SQL
}

criar keycloak keycloak "$KEYCLOAK_DB_PASSWORD"
criar iam iam "$IAM_DB_PASSWORD"
criar inv inv "$INVENTORY_DB_PASSWORD"
criar chk chk "$CHECKOUT_DB_PASSWORD"
criar tkt tkt "$TICKET_DB_PASSWORD"
criar tel tel "$TELEMETRY_DB_PASSWORD"
