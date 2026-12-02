// Rampa de leitura do catálogo (RNF de desempenho do catálogo; leitura pública).
// Uso: k6 run load-tests/catalogo-rampa.js  (BASE_URL padrão http://localhost:8080)
// Observação: o rate limit do gateway (LIMITE_*) responde 429 por IP; em teste local de
// uma só máquina, aumente os limites no .env ou conte 429 como resposta esperada.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE } from './lib/login.js';

const limitados = new Counter('respostas_429');

export const options = {
  scenarios: {
    rampa: {
      executor: 'ramping-vus',
      stages: [
        { duration: '30s', target: 20 },
        { duration: '1m', target: 100 },
        { duration: '30s', target: 0 },
      ],
    },
  },
  thresholds: {
    'http_req_duration{expected_response:true}': ['p(95)<500'],
    checks: ['rate>0.95'],
  },
};

export default function () {
  const lista = http.get(`${BASE}/api/eventos`, { tags: { rota: 'catalogo' } });
  if (lista.status === 429) {
    limitados.add(1);
  } else {
    check(lista, { 'catálogo 200': (r) => r.status === 200 });
    const eventos = lista.status === 200 ? lista.json() : [];
    if (eventos.length > 0) {
      const ev = eventos[Math.floor(Math.random() * eventos.length)];
      const d = http.get(`${BASE}/api/eventos/${ev.id}`, { tags: { rota: 'detalhe' } });
      if (d.status === 429) limitados.add(1);
      else check(d, { 'detalhe 200': (r) => r.status === 200 });
    }
  }
  sleep(1);
}
