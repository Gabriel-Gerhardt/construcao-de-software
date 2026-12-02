#!/bin/bash
# Tópicos do documento 3 (Pacote 2), tabela 3.2: partições, retenção e DLQ por tópico.
# Um broker (ADR aceito pelo grupo): fator de replicação 1 e min.insync.replicas 1.
set -euo pipefail
B="${KAFKA_BOOTSTRAP:-kafka:9092}"
K=/opt/kafka/bin/kafka-topics.sh

until $K --bootstrap-server "$B" --list >/dev/null 2>&1; do
  echo "aguardando Kafka em $B..."; sleep 2
done

criar() { # nome particoes retencao_ms
  $K --bootstrap-server "$B" --create --if-not-exists --topic "$1" --partitions "$2" \
    --replication-factor 1 --config retention.ms="$3" --config min.insync.replicas=1
  $K --bootstrap-server "$B" --create --if-not-exists --topic "$1.dlq" --partitions 1 \
    --replication-factor 1 --config retention.ms=1209600000
}

SETE_DIAS=604800000
TRES_DIAS=259200000
criar iam.contas.v1 3 $SETE_DIAS
criar inventario.catalogo.v1 3 $SETE_DIAS
criar inventario.reservas.v1 6 $SETE_DIAS
criar checkout.pedidos.v1 6 $SETE_DIAS
criar ingressos.v1 3 $SETE_DIAS
criar telemetria.navegacao.v1 3 $TRES_DIAS
$K --bootstrap-server "$B" --list
echo "tópicos criados"
