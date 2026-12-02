// Disputa pelo mesmo assento (requisito de domínio: zero overselling).
// N VUs tentam, ao mesmo tempo, criar pedido para o MESMO assento livre, cada um com a sua
// Idempotency-Key. Esperado: exatamente 1 resposta 201; as demais 409 (assento indisponível)
// ou 429 (rate limit do gateway). Qualquer segundo 201 é overselling e reprova o teste.
//
// Uso: DEMO_SENHA=... k6 run load-tests/disputa-assento.js
//      (opcionais: BASE_URL, USUARIO, EVENTO_ID, VUS)
import http from 'k6/http';
import { check, fail } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE, login, autenticado } from './lib/login.js';

const criados = new Counter('pedidos_criados');
const recusados = new Counter('pedidos_recusados_409');
const limitados = new Counter('respostas_429');

const VUS = Number(__ENV.VUS || 50);

export const options = {
  scenarios: {
    disputa: { executor: 'per-vu-iterations', vus: VUS, iterations: 1, maxDuration: '1m' },
  },
  thresholds: {
    // o próprio teste é o oráculo: no máximo um pedido criado para o assento
    pedidos_criados: ['count<=1'],
  },
};

export function setup() {
  if (!__ENV.DEMO_SENHA) fail('defina DEMO_SENHA');
  const token = login(__ENV.USUARIO || 'cliente@pulsepass.local', __ENV.DEMO_SENHA);
  const eventos = http.get(`${BASE}/api/eventos`).json();
  const ev = __ENV.EVENTO_ID ? { id: __ENV.EVENTO_ID } : eventos.find((e) => !e.esgotado);
  if (!ev) fail('nenhum evento publicado com lugares; publique um evento antes');
  const det = http.get(`${BASE}/api/eventos/${ev.id}`).json();
  for (const s of det.setores) {
    if (s.tipo !== 'NUMERADO' || s.disponiveis === 0) continue;
    const mapa = http.get(`${BASE}/api/eventos/${ev.id}/setores/${s.id}/assentos`).json();
    const livre = mapa.find((a) => a.estado === 'DISPONIVEL');
    if (livre) return { token, eventoId: ev.id, assentoId: livre.id };
  }
  fail('nenhum assento numerado disponível');
}

export default function (d) {
  const chave = `${__VU}-${Date.now()}-${Math.random()}`;
  const r = http.post(
    `${BASE}/api/pedidos`,
    JSON.stringify({ eventoId: d.eventoId, assentos: [d.assentoId] }),
    autenticado(d.token, { 'Idempotency-Key': chave }),
  );
  if (r.status === 201) criados.add(1);
  else if (r.status === 409) recusados.add(1);
  else if (r.status === 429) limitados.add(1);
  check(r, { 'resposta esperada (201/409/429/422)': (x) => [201, 409, 422, 429].includes(x.status) });
}
